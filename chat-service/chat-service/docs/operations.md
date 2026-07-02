# Operations and Failure Scenarios

이 문서는 운영 환경에서 발생할 수 있는 대표 장애를 `감지 -> 완화 -> 복구` 흐름으로 정리합니다. 기본 원칙은 `events` 테이블을 신뢰 가능한 원본(source of truth)으로 유지하고, WebSocket/Projection/Snapshot은 언제든 재생성 가능한 파생 상태로 다루는 것입니다.

## 1. 서버 인스턴스 장애

### 감지

- 로드밸런서 또는 Kubernetes liveness/readiness check 실패
- WebSocket disconnect 수 급증
- 이벤트 저장 성공률 감소
- 특정 인스턴스의 HTTP 5xx 증가

### 완화

- API 인스턴스를 2대 이상 실행하고 로드밸런서 뒤에 둡니다.
- 이벤트는 WebSocket broadcast 전에 DB에 먼저 저장합니다.
- 클라이언트는 연결이 끊기면 재연결 후 마지막으로 본 `sequenceNumber` 이후 이벤트를 다시 요청합니다.
- 인메모리 STOMP 브로커는 단일 인스턴스용이므로, 다중 인스턴스 운영에서는 Redis/RabbitMQ/Kafka broker relay로 교체합니다.

### 복구

- 실패 인스턴스를 재시작하거나 새 인스턴스로 교체합니다.
- 장애 시간대의 broadcast 실패 로그와 `events.sequence_number`를 비교합니다.
- DB에 커밋된 이벤트는 유실되지 않으므로, 클라이언트는 catch-up API로 누락 이벤트를 복구합니다.

## 2. DB 장애 또는 성능 저하

### 감지

- HikariCP connection pool exhaustion
- `POST /sessions/{id}/events` 지연 시간 증가
- 세션 row lock wait timeout 증가
- 이벤트 replay 또는 catch-up 조회의 slow query 증가
- DB CPU, I/O wait, active session 증가

### 완화

- 쓰기 경로에 request timeout을 적용하고, 클라이언트에는 재시도 가능한 에러를 반환합니다.
- 클라이언트는 같은 `clientEventId`로 재시도하여 중복 저장을 방지합니다.
- 상태 복원 요청은 snapshot을 활용해 replay 범위를 줄입니다.
- 읽기 부하는 read replica로 분리할 수 있습니다. 단, timeline 복원처럼 최신성이 중요한 요청은 replication lag를 고려해야 합니다.
- 락 경합이 큰 세션은 write rate limit 또는 메시지 큐 기반 순서 할당으로 전환합니다.

### 복구

- DB 연결 복구 후 이벤트 저장 실패 요청은 클라이언트 재시도로 다시 수집합니다.
- 비동기 Projection/Outbox를 도입한 경우, 미처리 outbox row를 재처리합니다.
- 세션별 sequence gap을 점검합니다.

```sql
SELECT session_id, sequence_number
FROM events
ORDER BY session_id, sequence_number;
```

- gap이 발견되면 원본 요청 로그, outbox, DLQ를 비교해 원인을 찾고 보상 이벤트를 발행합니다. append-only 원칙상 기존 이벤트를 직접 수정하지 않습니다.

## 3. 데이터 유실 또는 정합성 이슈

### 감지

- 예상보다 많은 unique constraint violation
- `(session_id, sequence_number)` 중복 또는 gap
- Projection lag 증가
- Snapshot 상태와 이벤트 replay 결과 불일치
- 같은 `clientEventId` 요청인데 payload가 다른 충돌 케이스

### 완화

- `events`는 append-only 원본으로 유지합니다.
- 이벤트 저장 멱등성은 `(session_id, client_event_id)` unique key로 보장합니다.
- Projection 업데이트는 `(session_id, sequence_number)` 기준으로 멱등 처리합니다.
- Snapshot 생성은 `(session_id, event_sequence)` unique key로 중복 생성을 방지합니다.
- 반복 실패 이벤트는 DLQ에 원본 payload, 예외, retry count를 함께 저장합니다.

### 복구

- Projection은 이벤트 로그를 sequence 1부터 다시 replay하여 재생성합니다.
- Snapshot은 신뢰 가능한 이벤트 스트림 기준으로 다시 생성합니다.
- 잘못 저장된 이벤트가 이미 커밋된 경우 삭제/수정 대신 보상 이벤트(compensating event)를 추가합니다.
- 충돌 이벤트는 격리하고, 운영자가 payload와 클라이언트 로그를 비교해 재처리 여부를 결정합니다.

## 4. 비동기 파이프라인 운영 설계

운영 환경에서는 이벤트 저장과 Projection/Snapshot 갱신을 강하게 결합하지 않습니다.

```text
HTTP/WebSocket command
  -> transaction: insert event + outbox
  -> worker polls outbox
  -> update projection / create snapshot
  -> mark processed
```

### 재시도

- outbox row에 `retry_count`, `next_retry_at`, `last_error`를 저장합니다.
- 지수 백오프 예시: 1초, 5초, 30초, 2분, 10분
- 최대 재시도 횟수를 넘으면 DLQ로 이동합니다.

### 멱등성

- Event append: `(session_id, client_event_id)`
- Projection apply: `(session_id, sequence_number)`
- Snapshot create: `(session_id, event_sequence)`

## 5. 부하 테스트 계획

제출 범위에서는 실제 측정 결과 대신 측정 계획을 문서화합니다.

### 시나리오

- 동시 세션 수: 1, 10, 100
- 초당 메시지 수: 10, 50, 100
- 중복 재시도 비율: 1%, 5%, 10%
- 순서가 뒤바뀐 client timestamp 비율: 10%

### 측정 지표

- 이벤트 저장 p50/p95/p99 latency
- DB lock wait time
- 이벤트 수에 따른 timeline restore latency
- duplicate suppression count
- WebSocket broadcast success/failure count
- Projection lag, DLQ count
