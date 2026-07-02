# Query and Index Optimization

## 1. 쿼리 / 인덱스 최적화

### Hot Path 1: Append Event (이벤트 추가)

새로운 이벤트가 발생했을 때 이를 `EVENTS` 테이블에 저장하는 과정입니다. 이때 세션 내에서 이벤트의 순서 정합성과 중복 방지(멱등성)가 중요합니다.

**SQL:**

```sql
-- 1. 세션의 현재 상태를 읽고 락을 획득하여 동시성 제어 및 시퀀스 번호 할당 준비
SELECT session_id, status
FROM sessions
WHERE session_id = :sessionId
FOR UPDATE;

-- 2. 클라이언트 이벤트 ID를 통해 중복 이벤트인지 확인 (멱등성 검사)
SELECT event_id
FROM events
WHERE session_id = :sessionId
  AND client_event_id = :clientEventId;

-- 3. 현재 세션의 마지막 서버 시퀀스 조회
SELECT sequence_number
FROM events
WHERE session_id = :sessionId
ORDER BY sequence_number DESC
FETCH FIRST 1 ROW ONLY;

-- 4. 새로운 이벤트 저장
INSERT INTO events (event_id, session_id, participant_id, event_type, client_event_id, payload, created_at, client_timestamp, sequence_number, is_processed)
VALUES (:eventId, :sessionId, :participantId, :eventType, :clientEventId, :payload, :createdAt, :clientTimestamp, :newSequenceNumber, 'N');
```

**인덱스 설계:**

```sql
-- 클라이언트 이벤트 ID 기반 멱등성 보장 (SESSION_ID와 CLIENT_EVENT_ID의 조합은 세션 내에서 유일해야 함)
CREATE UNIQUE INDEX uk_events_session_client ON events(session_id, client_event_id);
-- 세션 내 이벤트 순서 정합성 보장 (SESSION_ID와 SEQUENCE_NUMBER의 조합은 세션 내에서 유일해야 함)
CREATE UNIQUE INDEX uk_events_session_seq ON events(session_id, sequence_number);
-- 현재 구현은 마지막 이벤트 조회로 next sequence를 계산한다.
-- 운영 최적화가 필요하면 sessions.last_sequence_number 컬럼을 별도로 추가해 같은 락 안에서 증가시킨다.
```

**예상 병목 및 개선 방향:**

*   **세션별 락 경합**: 단일 세션에 많은 사용자가 동시에 이벤트를 작성할 경우 `SELECT ... FOR UPDATE` 구문에서 락 경합이 발생할 수 있습니다. 이는 동시성 측면에서 병목이 될 수 있습니다.
    *   **개선 방향**:
        *   세션 생성 시 미리 충분한 시퀀스 번호 범위를 예약하거나, 비동기 메시지 큐(예: Kafka)를 통해 이벤트 순서를 보장하고 병렬 처리를 늘릴 수 있습니다. 이 경우, 각 메시지 큐의 오프셋을 시퀀스 번호로 활용하거나 별도의 시퀀스 할당자를 두어 충돌을 줄입니다.
        *   운영 고도화 단계에서는 `last_sequence_number` 필드를 `sessions` 테이블에 저장하여 단일 레코드 업데이트로 최신 시퀀스를 관리하고, 이를 통해 마지막 이벤트 조회 비용을 줄일 수 있습니다.
*   **CLOB 데이터 쓰기 성능**: `payload` 필드가 CLOB 타입으로 대용량 데이터를 포함할 경우 쓰기 성능에 영향을 줄 수 있습니다.
    *   **개선 방향**: CLOB 데이터를 별도 테이블로 분리하거나, 이벤트 타입에 따라 경량화된 페이로드 구조를 사용하는 것을 고려할 수 있습니다.

### Hot Path 2: Resume / Event Catch-up (재연결/이벤트 따라잡기)

클라이언트가 세션에 재연결하거나, 오프라인 기간 동안 놓친 이벤트를 따라잡을 때 사용되는 쿼리입니다.

**SQL:**

```sql
-- 특정 세션의 특정 시퀀스 번호 이후 모든 이벤트를 순서대로 조회
SELECT event_id, session_id, participant_id, event_type, payload, created_at, client_timestamp, sequence_number
FROM events
WHERE session_id = :sessionId
  AND sequence_number > :lastSeenSequence
ORDER BY sequence_number ASC;
```

**인덱스 설계:**

```sql
-- SESSION_ID와 SEQUENCE_NUMBER를 기준으로 이벤트를 효율적으로 조회하고 정렬하기 위해 사용
CREATE INDEX ix_events_session_seq ON events(session_id, sequence_number);
```

**예상 병목 및 개선 방향:**

*   **대량의 이벤트 조회**: 클라이언트가 장시간 오프라인 상태였거나, 세션에 이벤트가 매우 많을 경우 한 번에 대량의 이벤트를 조회하게 되어 데이터베이스 부하가 증가할 수 있습니다.
    *   **개선 방향**:
        *   **페이징 처리**: 특정 시퀀스 범위 또는 개수 단위로 페이징하여 데이터를 점진적으로 가져오도록 클라이언트와 서버 간 프로토콜을 설계합니다.
        *   **경량화된 이벤트 반환**: 초기에는 주요 정보만 포함된 경량화된 이벤트 목록을 반환하고, 상세 페이로드는 필요시 별도 API 호출로 가져오도록 합니다.
        *   **스냅샷 활용**: 특정 시퀀스 이후의 이벤트만 리플레이하는 대신, 가장 최신 스냅샷을 먼저 로드하고 그 이후의 이벤트만 리플레이하여 리플레이 범위를 최소화합니다.
*   **CLOB 데이터 읽기**: `payload` 필드가 CLOB 타입이므로, 대량의 이벤트를 조회할 때 CLOB 데이터 읽기 및 전송 오버헤드가 발생할 수 있습니다.
    *   **개선 방향**: `payload` 필드가 큰 이벤트의 경우, 자주 조회되는 요약 정보만 별도 컬럼으로 분리하거나, `payload`를 압축하여 저장하는 것을 고려할 수 있습니다.

### Hot Path 3: Timeline Restore (특정 시점 상태 복원)

과거 특정 시점의 세션 상태(참여자 목록, 메시지 등)를 재구성하는 기능입니다.

**SQL:**

```sql
-- 1. 지정된 restorePoint 이전의 가장 최신 스냅샷 조회
SELECT snapshot_id, session_id, snapshot_time, event_sequence, state_payload
FROM snapshots
WHERE session_id = :sessionId
  AND snapshot_time <= :restorePoint
ORDER BY event_sequence DESC
FETCH FIRST 1 ROW ONLY;

-- 2. 스냅샷이 존재하면, 스냅샷 이후부터 restorePoint까지의 이벤트만 조회
-- (스냅샷이 없으면, 세션 시작부터 restorePoint까지 모든 이벤트 조회)
SELECT event_id, session_id, participant_id, event_type, payload, created_at, client_timestamp, sequence_number
FROM events
WHERE session_id = :sessionId
  AND created_at <= :restorePoint
  AND sequence_number > COALESCE(:snapshotEventSequence, 0) -- 스냅샷이 있으면 그 이후부터, 없으면 0부터
ORDER BY sequence_number ASC;
```

**인덱스 설계:**

```sql
-- 스냅샷 테이블에서 특정 세션의 최신 스냅샷을 효율적으로 조회
CREATE INDEX ix_snapshots_session_seq ON snapshots(session_id, event_sequence DESC);
-- 이벤트 테이블에서 시간 범위와 시퀀스 번호 기준으로 이벤트를 효율적으로 조회
CREATE INDEX ix_events_session_created ON events(session_id, created_at);
CREATE INDEX ix_events_session_seq ON events(session_id, sequence_number);
```

**예상 병목 및 개선 방향:**

*   **전체 이벤트 리플레이 비용**: 스냅샷이 없거나 스냅샷이 오래된 경우, 세션 시작부터 `restorePoint`까지 모든 이벤트를 리플레이해야 하므로 비용이 선형적으로 증가합니다. 활성 세션의 경우 이벤트 수가 매우 많아질 수 있습니다.
    *   **개선 방향**:
        *   **스냅샷 주기적 생성**: 활성 세션에 대해 일정 이벤트 수 또는 시간 간격마다 스냅샷을 자동 생성하는 기능을 구현하여 리플레이 범위를 최소화합니다.
        *   **프로젝션 비동기화**: 특정 시점 상태를 미리 계산하여 `Projection` 테이블에 저장해두고, `Timeline Restore` 시 이 `Projection` 데이터를 직접 조회하도록 합니다. 이는 조회 시 복원 비용을 O(1)에 가깝게 만들 수 있습니다. (비동기 처리 설계에서 더 자세히 다룸)
*   **정렬 비용**: `ORDER BY sequence_number ASC`는 `created_at` 인덱스를 사용할 경우 추가적인 정렬 작업이 필요할 수 있습니다.
    *   **개선 방향**: `(session_id, sequence_number)` 복합 인덱스가 이 쿼리에 더 효율적이므로 옵티마이저가 이를 선택하도록 유도하거나, 쿼리 힌트를 사용합니다. (현재 DDL에는 `ix_events_session_seq`가 존재)

## 2. 비동기 처리 설계

### Snapshot 생성 또는 Projection 업데이트를 비동기로 분리하는 경우의 구조

`Snapshot` 생성 및 `Projection` 업데이트는 세션의 현재 상태를 기반으로 이벤트를 리플레이하거나 집계하는 비용이 많이 드는 작업일 수 있습니다. 이를 동기적으로 처리하면 실시간 이벤트 처리 성능에 영향을 미치므로, 비동기 방식으로 분리하여 백그라운드에서 처리하도록 설계합니다.

**구조:**

1.  **이벤트 발생**: `EventController`에서 새로운 이벤트가 `EVENTS` 테이블에 저장됩니다.
2.  **이벤트 발행**: 이벤트 저장 완료 후, 해당 이벤트를 메시지 브로커(예: Kafka, RabbitMQ)의 특정 토픽으로 발행합니다. 이때 이벤트의 `session_id`, `sequence_number` 등의 메타데이터와 전체 페이로드를 포함할 수 있습니다.
3.  **비동기 워커/컨슈머**:
    *   **Snapshot 워커**: 메시지 브로커에서 이벤트를 구독합니다. 특정 세션에 대해 일정 이벤트 수(예: 1000개) 또는 일정 시간(예: 5분)마다 최신 상태 스냅샷을 생성하여 `SNAPSHOTS` 테이블에 저장합니다. 이때 이전 스냅샷의 `event_sequence` 이후부터 현재까지의 이벤트만 리플레이하여 상태를 구성합니다.
    *   **Projection 워커**: 메시지 브로커에서 이벤트를 구독하여 특정 비즈니스 로직에 필요한 프로젝션(예: 세션의 `unread_message_count`, `active_participants_list`)을 업데이트하는 `Projection` 테이블(별도)에 반영합니다.
4.  **재시도(Retry)**: 비동기 워커에서 Snapshot 생성 또는 Projection 업데이트 중 실패할 경우, 메시지 브로커의 재시도 메커니즘(예: Kafka의 Retriable Topic)을 활용하거나, 워커 내부에서 지수 백오프(Exponential Backoff) 전략을 사용하여 재시도합니다.
5.  **DLQ (Dead Letter Queue)**: 여러 번의 재시도에도 불구하고 실패하는 이벤트는 DLQ로 전송합니다. DLQ에 쌓인 이벤트는 별도의 모니터링 및 수동 개입을 통해 분석하고 처리합니다. (예: 데이터 포맷 오류, 비즈니스 로직 오류 등)
6.  **Idempotency (멱등성)**: 비동기 워커는 재처리 가능성을 고려하여 멱등적으로 설계해야 합니다.
    *   Snapshot 생성 시 `(session_id, event_sequence)`에 UNIQUE 제약을 두어 중복 생성을 방지합니다.
    *   Projection 업데이트 시, 업데이트 대상 필드의 현재 값을 확인하여 중복 반영을 방지하거나, 특정 이벤트 ID를 추적하여 이미 처리된 이벤트인지 확인합니다.

**설계 이점:**

*   **확장성**: 실시간 이벤트 처리와 백그라운드 작업을 분리하여 각각 독립적으로 확장할 수 있습니다.
*   **장애 내성**: 비동기 메시지 큐를 통해 이벤트가 영구적으로 저장되므로, 워커가 다운되더라도 이벤트가 유실되지 않고 재처리될 수 있습니다.
*   **성능 최적화**: 동기적인 DB 쓰기 부하를 줄여 메인 애플리케이션의 응답 속도를 향상시킵니다.

### 중복 실행 방지 설계

비동기 메시지 처리 시스템에서는 메시지 중복 전송이나 워커의 재시도로 인해 동일한 작업이 여러 번 실행될 수 있습니다. 이를 방지하기 위해 다음과 같은 방법을 사용합니다.

*   **메시지 고유 ID 활용**: 각 메시지에 고유한 ID(예: 이벤트의 `event_id`, Kafka의 `offset`)를 포함시키고, 워커는 이 ID를 사용하여 이미 처리된 메시지인지 여부를 추적합니다. 처리된 ID는 별도의 저장소(예: Redis, DB)에 저장하고, 재처리 시 검사합니다.
*   **DB Unique Constraint**: `SNAPSHOTS` 테이블의 `(session_id, event_sequence)`와 같이 결과물이 저장되는 테이블에 UNIQUE 제약을 두어 중복 저장을 데이터베이스 레벨에서 방지합니다.
*   **조건부 업데이트**: `UPDATE ... WHERE current_version = :expected_version`과 같이 낙관적 락(Optimistic Locking)을 사용하여 데이터의 특정 버전을 기반으로 업데이트를 수행하고, 버전이 일치하지 않으면 중복 실행으로 간주하여 작업을 재시도하거나 무시합니다.
*   **분산 락**: 분산 락(예: Redisson, Apache ZooKeeper)을 사용하여 특정 세션이나 작업에 대해 한 번에 하나의 워커만 처리하도록 보장합니다.
