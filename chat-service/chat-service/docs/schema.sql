-- # Real-time Chat Service Database Schema (Oracle SQL)

-- ## 1. ERD (Entity Relationship Diagram) Overview (PlantUML)

-- 아래 PlantUML 코드를 사용하여 ERD를 시각화할 수 있습니다.
-- PlantUML 온라인 렌더러(http://www.plantuml.com/plantuml/): 코드를 복사하여 붙여넣으면 즉시 ERD 이미지를 생성합니다.
-- VS Code PlantUML 확장 프로그램: 코드 편집기 내에서 ERD를 미리 볼 수 있습니다.

-- ```plantuml
-- @startuml
-- hide circle
-- skinparam linetype ortho
-- skinparam defaultFontSize 14

-- entity "SESSIONS" {
--   * session_id : VARCHAR2(36) <<PK>>
--   --
--   start_time : TIMESTAMP
--   end_time : TIMESTAMP
--   status : VARCHAR2(20)
--   created_by : VARCHAR2(36)
--   created_at : TIMESTAMP
-- }

-- entity "PARTICIPANTS" {
--   * participant_id : VARCHAR2(36) <<PK>>
--   --
--   session_id : VARCHAR2(36) <<FK>>
--   user_id : VARCHAR2(36)
--   join_time : TIMESTAMP
--   leave_time : TIMESTAMP
--   status : VARCHAR2(20)
-- }

-- entity "EVENTS" {
--   * event_id : VARCHAR2(36) <<PK>>
--   --
--   session_id : VARCHAR2(36) <<FK>>
--   participant_id : VARCHAR2(36) <<FK>>
--   event_type : VARCHAR2(50)
--   client_event_id : VARCHAR2(80)
--   payload : CLOB (JSON)
--   created_at : TIMESTAMP
--   client_timestamp : TIMESTAMP
--   sequence_number : NUMBER(19)
--   is_processed : CHAR(1)
-- }

-- entity "SNAPSHOTS" {
--   * snapshot_id : VARCHAR2(36) <<PK>>
--   --
--   session_id : VARCHAR2(36) <<FK>>
--   snapshot_time : TIMESTAMP
--   event_sequence : NUMBER(19)
--   state_payload : CLOB (JSON)
-- }

-- SESSIONS ||--o{ PARTICIPANTS : "has"
-- SESSIONS ||--o{ EVENTS : "generates"
-- PARTICIPANTS ||..o{ EVENTS : "participates in"
-- SESSIONS ||--o{ SNAPSHOTS : "captures"

-- @enduml
-- ```

-- ## 2. 테이블 스키마 및 인덱스 설계 근거

-- ### 테이블 설계 원칙
-- *   **정규화**: 대부분의 테이블은 3차 정규화 이상을 따르며, 데이터 중복을 최소화하고 데이터 무결성을 유지합니다.
-- *   **비정규화 (JSONB / CLOB IS JSON)**: `EVENTS.payload`와 `SNAPSHOTS.state_payload` 필드는 JSON 형태의 데이터를 저장하기 위해 CLOB (Oracle 12cR2 이상에서는 JSON 데이터 타입 지원) `CHECK (payload IS JSON)` 제약 조건을 사용하여 비정규화했습니다. 이는 유연한 스키마와 이벤트/스냅샷 내용의 다양한 변화에 대응하기 위함입니다. JSONB(PostgreSQL)와 유사하게 내부 파싱 및 인덱싱이 가능하여 복잡한 이벤트 데이터에 대한 빠른 조회를 지원합니다.
-- *   **Idempotency Key**: `EVENTS.client_event_id`는 클라이언트 측에서 발생한 이벤트의 고유 ID로, 중복 이벤트 발생 시 서버에서 이를 감지하고 중복 저장을 방지하는 멱등성(Idempotency)을 보장하는 역할을 합니다. `uk_events_session_client` 인덱스를 통해 이를 강제합니다.
-- *   **TIMESTAMP**: 애플리케이션은 `LocalDateTime`을 사용하고, 운영에서는 모든 시간을 UTC로 저장한다는 규칙을 둡니다.

-- ### SESSIONS 테이블
-- 채팅 세션의 메타데이터를 관리합니다.
CREATE TABLE sessions (
  session_id VARCHAR2(36) PRIMARY KEY,          -- 세션 고유 ID
  start_time TIMESTAMP NOT NULL,                  -- 세션 시작 시각 (UTC)
  end_time TIMESTAMP NULL,                        -- 세션 종료 시각 (UTC)
  status VARCHAR2(20) NOT NULL,                   -- 세션 상태 (ONGOING, COMPLETED)
  created_by VARCHAR2(36) NOT NULL,              -- 세션 생성자 User ID
  created_at TIMESTAMP NOT NULL                   -- 세션 생성 시각 (UTC)
);
-- 인덱스 설계 근거:
-- *   `ix_sessions_status_created`: 특정 상태(예: 진행 중인 세션)의 세션을 생성 시각 역순으로 조회하는 쿼리 (`GET /sessions`)에 최적화됩니다.

-- ### PARTICIPANTS 테이블
-- 각 세션에 참여한 사용자 정보를 관리합니다.
CREATE TABLE participants (
  participant_id VARCHAR2(36) PRIMARY KEY,      -- 참여자 고유 ID
  session_id VARCHAR2(36) NOT NULL,             -- 세션 ID (FK)
  user_id VARCHAR2(36) NOT NULL,                -- 사용자 User ID
  join_time TIMESTAMP NOT NULL,                 -- 참여 시각 (UTC)
  leave_time TIMESTAMP NULL,                    -- 퇴장 시각 (UTC)
  status VARCHAR2(20) NOT NULL,                 -- 참여 상태 (ONLINE, OFFLINE)
  CONSTRAINT fk_participants_session FOREIGN KEY (session_id) REFERENCES sessions(session_id),
  CONSTRAINT uk_participants_session_user UNIQUE (session_id, user_id) -- 한 세션에 동일 유저 중복 참여 방지
);
-- 인덱스 설계 근거:
-- *   `ix_participants_user_session`: 특정 사용자가 참여한 세션 목록을 조회하거나, 특정 세션에 특정 사용자가 참여했는지 확인하는 쿼리에 최적화됩니다.

-- ### EVENTS 테이블
-- Event Sourcing의 핵심으로, 모든 채팅 이벤트 및 세션 변경 이력을 저장합니다.
CREATE TABLE events (
  event_id VARCHAR2(36) PRIMARY KEY,                -- 이벤트 고유 ID
  session_id VARCHAR2(36) NOT NULL,                 -- 세션 ID (FK)
  participant_id VARCHAR2(36) NULL,                 -- 이벤트 발생 참여자 ID (FK, 메시지 등)
  event_type VARCHAR2(50) NOT NULL,                 -- 이벤트 타입 (message, join, leave, disconnect, reconnect, edit_message, delete_message 등)
  client_event_id VARCHAR2(80) NOT NULL,            -- 클라이언트 측 멱등성 키 (세션 내 유일)
  payload CLOB NOT NULL CHECK (payload IS JSON),    -- 이벤트 페이로드 (JSON 형태, 메시지 내용, 기타 이벤트 데이터)
  created_at TIMESTAMP NOT NULL,                    -- 서버 수신 및 저장 시각 (UTC)
  client_timestamp TIMESTAMP NULL,                  -- 클라이언트 측 이벤트 발생 시각 (UTC)
  sequence_number NUMBER(19) NOT NULL,              -- 세션 내 서버 측 순서 번호 (정합성 보장)
  is_processed CHAR(1) DEFAULT 'N' NOT NULL,        -- Projection/Snapshot 생성 시 처리 여부 (확장성 고려, 기본 'N')
  CONSTRAINT fk_events_session FOREIGN KEY (session_id) REFERENCES sessions(session_id),
  CONSTRAINT fk_events_participant FOREIGN KEY (participant_id) REFERENCES participants(participant_id),
  CONSTRAINT uk_events_session_seq UNIQUE (session_id, sequence_number),        -- 세션 내 이벤트 순서 고유성 보장
  CONSTRAINT uk_events_session_client UNIQUE (session_id, client_event_id)      -- 세션 내 클라이언트 이벤트 멱등성 보장
);
-- 인덱스 설계 근거:
-- *   `uk_events_session_seq` (핫패스): 특정 세션의 이벤트를 `sequence_number` 순서로 조회하는 쿼리 (`GET /sessions/{id}/events`, `GET /sessions/{id}/timeline`)에 필수적입니다. Event Sourcing 리플레이 및 상태 복원에 핵심적인 인덱스입니다.
-- *   `ix_events_session_created`: 특정 세션의 이벤트를 시간 역순으로 빠르게 조회하는 데 사용될 수 있습니다. (주로 디버깅/로그 용도)

-- ### SNAPSHOTS 테이블
-- 특정 시점의 세션 상태를 직렬화하여 저장하여, Event Sourcing 리플레이 비용을 줄입니다.
CREATE TABLE snapshots (
  snapshot_id VARCHAR2(36) PRIMARY KEY,             -- 스냅샷 고유 ID
  session_id VARCHAR2(36) NOT NULL,                 -- 세션 ID (FK)
  snapshot_time TIMESTAMP NOT NULL,                 -- 스냅샷 생성 시각 (UTC)
  event_sequence NUMBER(19) NOT NULL,               -- 이 스냅샷이 포착한 마지막 이벤트의 시퀀스 번호
  state_payload CLOB NOT NULL CHECK (state_payload IS JSON), -- 직렬화된 세션 상태 (JSON 형태)
  CONSTRAINT fk_snapshots_session FOREIGN KEY (session_id) REFERENCES sessions(session_id),
  CONSTRAINT uk_snapshots_session_seq UNIQUE (session_id, event_sequence) -- 세션 내 스냅샷 시퀀스 고유성 보장
);
-- 인덱스 설계 근거:
-- *   `uk_snapshots_session_seq` (핫패스): 특정 세션의 가장 최신 스냅샷을 빠르게 조회하는 쿼리에 최적화됩니다. `event_sequence` 역방향 스캔으로 최신 스냅샷을 효율적으로 찾을 수 있습니다. 상태 복원 시 리플레이 시작점을 찾기 위해 사용됩니다.

CREATE INDEX ix_sessions_status_created ON sessions(status, created_at);
CREATE INDEX ix_participants_user_session ON participants(user_id, session_id);
CREATE INDEX ix_events_session_created ON events(session_id, created_at);
CREATE INDEX ix_snapshots_session_time ON snapshots(session_id, snapshot_time);

-- `uk_events_session_seq`, `uk_events_session_client`, `uk_snapshots_session_seq`는
-- 정합성을 보장하는 UNIQUE 제약이면서 주요 조회 경로에서 인덱스로도 사용됩니다.
