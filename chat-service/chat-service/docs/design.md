# Design

## Scope

This service implements a minimal but working 1:1 chat backend. It favors deterministic event ordering and clear recovery semantics over product-level UX. Authentication, authorization, frontend UI, and production deployment automation are out of scope.

## Domain Model

- `sessions`: session lifecycle. Status is `ONGOING`, `COMPLETED`.
- `participants`: user membership and presence for a session.
- `events`: append-only event log for `message`, `join`, `leave`, `disconnect`, `reconnect`, `edit_message`, `delete_message`.
- `snapshots`: serialized restored state at a server sequence boundary.

Relationships (참고: 자세한 ERD는 `docs/erd.html` 또는 `docs/schema.sql`의 PlantUML 코드를 참조하십시오):

```text
sessions 1 -- N participants
sessions 1 -- N events
participants 1 -- N events
sessions 1 -- N snapshots
```

## Ordering Strategy (순서 뒤바뀜 처리)

클라이언트는 오래되거나 순서가 뒤바뀐 타임스탬프를 보낼 수 있으므로, 클라이언트 시간은 메타데이터로만 저장됩니다. 결정론적 순서(deterministic ordering)의 핵심 키는 다음과 같습니다:

```text
(session_id, sequence_number)
```

이벤트가 추가될 때, 서비스는 세션 레코드에 대한 비관적 락(pessimistic lock)을 획득하고, 마지막 이벤트 시퀀스를 읽어 `last + 1`로 새로운 이벤트를 작성합니다. 이는 세션당 단일한 전체 순서(total order)를 생성합니다. 높은 처리량이 요구되는 운영 시스템에서는 샤드(shard)별 DB 시퀀스, DB 조정 기능을 가진 Redis 원자적 카운터, 또는 Kafka 파티션 오프셋 등으로 대체될 수 있습니다.

## Duplicate Event Strategy (중복 이벤트 방지)

클라이언트는 `clientEventId`를 제공합니다. 데이터베이스는 다음을 강제합니다:

```text
unique(session_id, client_event_id)
```

애플리케이션은 삽입 전에 이 키를 확인합니다. 중복 요청이 도착하면, 이미 존재하는 이벤트가 `duplicate=true`와 함께 반환되므로, 재시도하는 클라이언트는 메시지를 이중으로 적용하지 않고 작업을 재개할 수 있습니다.

## Real-time Delivery (실시간 메시지 송수신)

구현된 전송 방식은 WebSocket 위에 STOMP를 사용합니다:

- 엔드포인트: `/ws`
- 토픽: `/topic/sessions/{sessionId}`

이벤트 테이블이 여전히 신뢰할 수 있는 단일 소스(source of truth)이며, WebSocket 전송은 최선을 다하는(best-effort) 알림입니다. 재연결하는 클라이언트는 `GET /sessions/{id}/events?from={lastSeenSequence}`를 호출하여 놓친 이벤트를 따라잡아야 합니다.

## State Restore (이벤트 기반 상태 복원 기능)

`GET /sessions/{id}/timeline?at=...` API는 서버 시퀀스 순서로 `restorePoint`까지 이벤트를 리플레이(replay)하여 세션 상태를 복원합니다.

**프로젝션 또는 리플레이 전략:**

*   **스냅샷 + 이벤트 리플레이 방식 채택**: 모든 이벤트를 처음부터 리플레이하는 방식(`전체 이벤트 리플레이`)은 세션의 이벤트 수가 많아질수록 복원 비용이 기하급수적으로 증가합니다. 따라서 본 설계에서는 `Snapshot`을 활용하여 리플레이 시작점을 최적화하는 방식을 채택합니다.
*   **복원 흐름**:
    1.  `restorePoint` 이전에 생성된 가장 최신 `Snapshot`을 로드합니다.
    2.  `Snapshot`이 있다면, 해당 스냅샷의 `event_sequence` 이후부터 `restorePoint`까지의 이벤트만 `EVENTS` 테이블에서 조회합니다.
    3.  `Snapshot`이 없다면, 세션의 시작부터 `restorePoint`까지 모든 이벤트를 `EVENTS` 테이블에서 조회합니다.
    4.  조회된 이벤트를 `sequence_number` 순서로 리플레이하여 참여자 `presence` 전환(`join`, `reconnect` -> 온라인; `leave`, `disconnect` -> 오프라인) 및 메시지 이벤트(`message`)를 가시적인 메시지 목록에 추가합니다.
    5.  복원된 상태와 함께 `restoredThroughSequence` (복원에 사용된 마지막 이벤트 시퀀스 번호)를 반환합니다.

**복원 비용과 성능 고려:**

*   **인덱스**: `EVENTS` 테이블의 `(session_id, sequence_number)` 복합 인덱스는 이벤트 리플레이 시 순차 접근 및 범위 조회에 최적화되어 있습니다. `SNAPSHOTS` 테이블의 `(session_id, event_sequence DESC)` 인덱스는 가장 최신 스냅샷을 빠르게 찾는 데 활용됩니다.
*   **스냅샷 주기**: 현재는 수동 API (`POST /sessions/{id}/snapshots`)로 스냅샷을 생성하지만, 운영 환경에서는 활성 세션에 대해 일정 이벤트 수(예: 1000개) 또는 일정 시간 간격(예: 5분)마다 자동으로 스냅샷을 생성하는 메커니즘을 구현하여 리플레이 범위를 최소화할 수 있습니다. (비동기 처리 설계에서 더 자세히 다룸)
*   **저장 포맷**: `SNAPSHOTS.state_payload`는 JSON 형태로 세션 상태를 직렬화하여 저장합니다. 이는 유연한 스키마 변경에 대응하면서도, 빠른 파싱을 통해 상태 복원 성능을 유지합니다.

## Reconnection Consistency (재연결 시 데이터 정합성 유지)

클라이언트 재연결 시 데이터 정합성을 유지하는 방식은 다음과 같습니다:

1.  **클라이언트 상태 저장**: 클라이언트는 서버로부터 받은 마지막 이벤트의 `sequenceNumber`를 로컬에 저장합니다.
2.  **WebSocket 재연결**: 클라이언트는 WebSocket (`/ws`)에 재연결하고, 해당 세션 토픽 (`/topic/sessions/{sessionId}`)에 재구독합니다.
3.  **누락된 이벤트 요청**: 클라이언트는 `GET /sessions/{id}/events?from={lastSeenSequence+1}` API를 호출하여 오프라인 기간 동안 놓친 모든 이벤트를 요청합니다.
4.  **이벤트 적용**: 클라이언트는 수신한 누락 이벤트를 `sequence_number` 순서대로 자신의 로컬 상태에 적용하여 최신 상태를 반영합니다.
5.  **멱등성 기반 재전송**: 클라이언트가 메시지 전송 후 서버 응답을 받지 못해 재전송하는 경우, 이전에 사용했던 동일한 `clientEventId`를 다시 사용합니다. 서버는 이 `clientEventId`를 통해 중복된 요청임을 식별하고 기존 이벤트를 반환함으로써 메시지가 이중으로 적용되는 것을 방지합니다.

## Horizontal Scaling (서버 수평 확장 시 세션 분산 및 상태 저장 전략)

백엔드 서비스의 수평 확장을 위해 다음과 같은 전략을 사용합니다:

*   **데이터베이스 기반 상태 저장**: 모든 세션 상태(세션, 참여자, 이벤트, 스냅샷)는 관계형 데이터베이스(Oracle)에 저장됩니다. 데이터베이스가 신뢰할 수 있는 단일 소스이므로, 어떠한 API 인스턴스도 REST 쓰기 요청을 처리할 수 있습니다.
*   **WebSocket 브로커 외부화**: 현재는 인메모리 STOMP 브로커를 사용하지만, 여러 인스턴스로 확장하기 위해서는 외부 메시지 브로커(예: Redis Pub/Sub, RabbitMQ, Kafka)를 활용한 브로커 릴레이로 대체해야 합니다. 이를 통해 어떤 인스턴스에서 이벤트가 발생하든 모든 연결된 클라이언트에 실시간으로 메시지를 전파할 수 있습니다.
*   **세션 분산**: 특별한 세션 고정(session stickiness) 없이 로드 밸런서가 트래픽을 임의의 API 인스턴스로 분산해도 무방합니다. 중요한 것은 이벤트 순서 할당이 공유되고 내구성을 갖춘 계층에서 이루어지는 것입니다 (현재 DB의 비관적 락 기반).
*   **비동기 워커 분산**: `Projection` 업데이트나 `Snapshot` 생성 같은 비동기 작업은 컨슈머 그룹(Consumer Group) 멤버로 구현하고 `session_id`와 같은 키를 기준으로 메시지 파티션을 나누어 처리하면 병렬 처리 및 워크로드 분산이 가능합니다.

## Observability (관측 가능성 설계)

시스템의 상태를 파악하고 문제를 진단하기 위한 관측 가능성(Observability)은 다음과 같이 설계합니다.

### 로그 (Logs)

*   **필수 정보 포함**: 모든 중요한 작업(이벤트 수집, 세션 생성, 상태 복원 등) 로그에 `sessionId`, `eventId`, `clientEventId`, `sequenceNumber`, `eventType`와 같은 핵심 식별자를 포함합니다.
*   **중복 이벤트 감지**: 중복 이벤트가 감지되어 처리될 때 `duplicate=true`와 같은 플래그와 함께 상세 로그를 남깁니다.
*   **상태 복원 작업**: 상태 복원 작업의 `duration` 및 `replayed event count`를 로그로 기록하여 성능 모니터링에 활용합니다.
*   **에러 및 경고**: 애플리케이션의 에러, 경고, 예외 상황은 상세 스택 트레이스와 함께 기록합니다.

### 메트릭 (Metrics)

Prometheus, Grafana와 같은 모니터링 시스템과 연동을 가정하여 다음과 같은 핵심 메트릭을 수집합니다:

*   **이벤트 처리량 및 지연 시간**: `event.append.latency`, `event.append.rate` (이벤트 저장 요청 처리 속도 및 지연 시간)
*   **중복 이벤트 카운트**: `event.duplicate.count` (중복으로 처리된 이벤트 수)
*   **WebSocket 관련**: `websocket.broadcast.failures` (WebSocket 브로드캐스트 실패 횟수), `websocket.connection.count` (현재 활성 WebSocket 연결 수)
*   **상태 복원 성능**: `restore.latency`, `restore.replay.count` (상태 복원 API 응답 시간 및 리플레이된 이벤트 수)
*   **데이터베이스 관련**: `db.lock.wait.time` (데이터베이스 락 대기 시간), `db.connection.pool.active` (활성 DB 커넥션 수)
*   **비동기 파이프라인**: `projection.lag.seconds` (Projection 업데이트 지연 시간, 비동기 파이프라인 도입 시)

### 추적 (Tracing)

OpenTelemetry 또는 Zipkin과 같은 분산 트레이싱 시스템을 활용하여 요청의 흐름을 추적합니다.

*   **ID 전파**: HTTP 요청 및 WebSocket 핸드셰이크에서 `traceId`와 `spanId`를 전파합니다.
*   **스팬 생성**: 데이터베이스 삽입, 시퀀스 할당, WebSocket 브로드캐스트, 이벤트 리플레이 등 주요 작업 주변에 스팬(span)을 생성하여 각 작업의 실행 시간과 종속성을 시각화합니다.
*   **에러 추적**: 트레이싱을 통해 특정 요청 흐름에서 발생한 에러를 쉽게 파악하고 근본 원인을 분석할 수 있습니다.

## 비동기 처리 구조 (Async Projection and Snapshot Design)

이벤트 발생 시 즉시 처리되지 않아도 되는 `Projection` 업데이트 및 `Snapshot` 생성 작업은 비동기 방식으로 분리하여 메인 트랜잭션의 부하를 줄이고 시스템의 확장성 및 장애 내성을 높입니다.

**구조:**

```text
API -> EVENTS 테이블 저장 (동기) -> Outbox 패턴 (동일 트랜잭션) -> 메시지 브로커 (Kafka/RabbitMQ) -> 비동기 워커 (컨슈머) -> Projection/Snapshot 테이블 업데이트
```

*   **Outbox 패턴**: `EVENTS` 테이블에 이벤트가 성공적으로 저장되는 트랜잭션과 동일한 트랜잭션 내에서 `outbox` 테이블(별도)에 메시지 발행에 필요한 정보를 기록합니다. 이를 통해 이벤트 저장과 메시지 발행 간의 원자성(atomicity)을 보장합니다.
*   **메시지 브로커**: `outbox` 테이블에 기록된 메시지는 별도의 Outbox Relayer 프로세스(예: Debezium, 자체 구현)에 의해 메시지 브로커(Kafka, RabbitMQ 등)로 발행됩니다.
*   **비동기 워커**:
    *   **Snapshot 워커**: 메시지 브로커에서 이벤트를 구독하여 `SNAPSHOTS` 테이블을 업데이트합니다. 특정 세션에 대해 일정 이벤트 수 또는 시간 간격마다 스냅샷을 생성하여 리플레이 범위를 최소화합니다.
    *   **Projection 워커**: 메시지 브로커에서 이벤트를 구독하여 특정 비즈니스 로직에 필요한 프로젝션(예: `SessionProjection` 테이블)을 계산하고 업데이트합니다.
*   **재시도(Retry) 및 DLQ(Dead Letter Queue)**:
    *   **지수 백오프 재시도**: 비동기 워커에서 Snapshot/Projection 업데이트 중 일시적인 오류가 발생할 경우, 지수 백오프 전략을 사용하여 메시지를 재시도합니다. (예: 1초, 2초, 4초 후 재시도)
    *   **DLQ**: 반복적인 재시도에도 불구하고 처리되지 않는 메시지(포이즌 메시지)는 DLQ로 전송합니다. DLQ 메시지는 별도로 모니터링하고 수동으로 분석하여 원인을 파악하고 해결합니다.
*   **Idempotency (멱등성)**: 비동기 워커는 메시지 중복 처리 가능성을 고려하여 멱등적으로 설계합니다.
    *   `Snapshot` 생성/업데이트 시 `(session_id, event_sequence)`와 같은 고유 제약을 활용하여 데이터베이스 레벨에서 중복 저장을 방지합니다.
    *   `Projection` 업데이트 시, 업데이트 대상 필드의 현재 값을 확인하거나 `version` 필드를 사용하여 낙관적 락을 구현하여 중복 반영을 방지합니다.

## Trade-offs (설계 트레이드오프)

*   **서버 시퀀스 기반 순서 vs 동시성**: 서버 측 시퀀스 번호 할당은 이벤트의 결정론적 순서와 상태 복원의 정합성을 보장하지만, 단일 세션에 대한 쓰기 시 락 경합으로 인해 동시성 성능에 병목이 발생할 수 있습니다. 높은 동시성이 요구되는 경우, 분산 시퀀스 할당 또는 이벤트 스트림 파티셔닝 전략을 고려해야 합니다.
*   **JSON 페이로드 vs 스키마 유연성**: `EVENTS.payload` 및 `SNAPSHOTS.state_payload`에 JSON 형태의 데이터를 사용함으로써 이벤트 스키마의 유연한 진화를 가능하게 합니다. 하지만 이는 컴파일 시점의 스키마 유효성 검증을 약화시키고, 애플리케이션 레벨에서 추가적인 파싱 로직과 유효성 검증이 필요하다는 트레이드오프가 있습니다.
*   **수동 스냅샷 vs 자동화된 스냅샷**: 현재는 수동 스냅샷 생성 API를 제공하여 구현의 복잡성을 낮췄습니다. 하지만 운영 환경에서는 자동화된 스냅샷 생성 스케줄링이 리플레이 비용 최적화에 필수적입니다. 이는 비동기 파이프라인과 연계하여 구현할 수 있습니다.
*   **인메모리 WebSocket 브로커 vs 외부 브로커**: 로컬 개발 및 단일 인스턴스 환경에서는 인메모리 WebSocket 브로커가 간편하지만, 다중 인스턴스 환경에서의 수평 확장을 위해서는 Redis Pub/Sub, Kafka 등 외부 메시지 브로커를 반드시 사용해야 합니다.

## 장애 대응 시나리오

장애 대응 시나리오는 `docs/operations.md` 문서에서 상세하게 다룹니다. 해당 문서에서 서버 다운, DB 장애 또는 성능 저하, 데이터 유실 또는 정합성 이슈에 대한 감지, 완화, 복구 흐름을 확인할 수 있습니다.
