# Real-time Chat Service with Event Sourcing

1:1 실시간 채팅/통신 서비스를 설계 및 구현하고, 이벤트 기반으로 특정 시점의 대화 상태를 복원하는 기능을 목표로 하는 과제 구현입니다. 구현 완성도와 함께 설계 근거, 트레이드오프 설명, 문서 품질을 종합적으로 평가합니다.

## 프로젝트 목적 및 주요 의사결정 요약

본 프로젝트는 실시간 메시지 송수신, 사용자 참여/퇴장 처리, 사용자 존재(presence) 관리, 이벤트/메시지 수집 API 구현, 중복/순서 뒤바뀜 이벤트 처리, 그리고 Event Sourcing 기반의 특정 시점 세션 상태 복원 기능을 핵심 목표로 합니다.

**주요 의사결정:**
*   **기술 스택**: Spring Boot를 선택하여 빠르고 효율적인 백엔드 개발 및 REST API, WebSocket(STOMP) 구현에 집중했습니다. Java 17 및 최신 Spring Boot 버전을 활용하여 안정적이고 성능 좋은 애플리케이션을 구축합니다.
*   **데이터베이스**: 로컬 개발 및 채점 편의를 위해 H2를 기본으로 사용하지만, 운영 환경을 Oracle 기준으로 설계하고 문서화했습니다. 이는 실제 엔터프라이즈 환경에서의 데이터베이스 활용 능력을 보여주기 위함입니다.
*   **이벤트 중복 및 순서 처리**: 클라이언트 이벤트 ID와 서버 측 시퀀스 번호를 조합하여 중복 이벤트 방지(멱등성) 및 메시지 순서 정합성을 보장합니다. 세션 변경 시 비관적 락(`SELECT ... FOR UPDATE`)을 사용하여 동시성 문제를 최소화합니다.
*   **상태 복원 (Event Sourcing)**: `Event` 테이블에 모든 변경 이력을 저장하고, `Snapshot`을 활용하여 특정 시점의 세션 상태를 효율적으로 복원하도록 설계했습니다. Snapshot은 수동 API로 생성하며, 비동기 파이프라인으로 확장 가능하도록 고려했습니다.
*   **문서화**: 구현 외에 OpenAPI, DB 스키마, 쿼리 최적화, 설계 문서, 운영 문서를 통해 요구사항을 충족합니다.

## Tech Stack

- Java 17
- Spring Boot 3.2
- Spring Web, Spring Data JPA, Spring WebSocket(STOMP)
- H2(local default), Oracle JDBC(runtime dependency)
- Lombok

H2는 채점/로컬 실행을 쉽게 하기 위한 기본 프로파일입니다. 운영 가정은 Oracle 기준으로 문서화했습니다. 이는 엔터프라이즈 환경에서의 안정성과 확장성을 고려한 선택입니다.

Oracle로 실행하려면 먼저 [docs/schema.sql](docs/schema.sql)을 적용한 뒤 아래처럼 실행합니다.

```bash
ORACLE_JDBC_URL='jdbc:oracle:thin:@localhost:1521/XEPDB1' \
ORACLE_USERNAME='APP_OWNER' \
ORACLE_PASSWORD='<your-password>' \
mvn spring-boot:run -Dspring-boot.run.profiles=oracle
```

## Run

```bash
mvn spring-boot:run
```

기본 포트는 `8080`입니다.

H2 콘솔:

```text
http://localhost:8080/h2-console
JDBC URL: jdbc:h2:mem:chatdb;MODE=Oracle;DATABASE_TO_UPPER=false
User: sa
Password: <empty>
```

## REST Smoke Test

### 1. 세션 생성

```bash
curl -s -X POST http://localhost:8080/api/sessions \
  -H 'Content-Type: application/json' \
  -d '{"createdBy":"user-a","initialParticipantUserId":"user-a"}'
```

응답의 `sessionId`를 이후 요청에 사용합니다.

### 2. 참여

```bash
curl -s -X POST 'http://localhost:8080/api/sessions/{sessionId}/join?userId=user-b'
```

### 3. 메시지 이벤트 저장

```bash
curl -s -X POST http://localhost:8080/api/sessions/{sessionId}/events \
  -H 'Content-Type: application/json' \
  -d '{
    "clientEventId": "msg-user-a-001",
    "userId": "user-a",
    "eventType": "message",
    "messageContent": "hello",
    "clientTimestamp": "2026-07-01T10:00:00"
  }'
```

동일한 `clientEventId`로 재요청하면 기존 이벤트를 반환하고 `duplicate=true`가 내려갑니다.

### 4. 이벤트 조회

```bash
curl -s 'http://localhost:8080/api/sessions/{sessionId}/events?from=1&to=100'
```

### 5. 특정 시점 상태 복원

```bash
curl -s 'http://localhost:8080/api/sessions/{sessionId}/timeline'
```

### 6. 스냅샷 생성

```bash
curl -s -X POST http://localhost:8080/api/sessions/{sessionId}/snapshots
```

## WebSocket

- STOMP endpoint: `/ws`
- Subscribe: `/topic/sessions/{sessionId}`
- 이벤트는 `POST /api/sessions/{sessionId}/events`로 저장될 때 해당 topic으로 broadcast됩니다.

## 제출 문서

- API spec: [docs/openapi.yml](docs/openapi.yml)
- ERD diagram: [docs/erd.html](docs/erd.html)
- 설계 문서: [docs/design.md](docs/design.md)
- 쿼리/인덱스 문서: [docs/query-optimization.md](docs/query-optimization.md)
- 장애 대응/운영 문서: [docs/operations.md](docs/operations.md)
- DDL: [docs/schema.sql](docs/schema.sql)

## 제출 체크리스트

- [x] README: 실행 방법, 환경 구성, 주요 의사결정 요약
- [x] API 명세: OpenAPI 3.0 문서
- [x] ERD + 핵심 DDL: HTML/SVG ERD와 Oracle 기준 DDL
- [x] 주요 쿼리 2~3개 + 인덱스 근거 + 병목 설명
- [x] 설계 문서: 재연결, 중복 처리, 확장성, 관측 가능성, 장애 대응
- [x] 이벤트 기반 상태 복원 설계 및 구현 결과
- [x] Snapshot/Projection 고도화 설계: Snapshot API 구현, Projection/Outbox/DLQ는 문서화
- [ ] 부하 테스트 결과와 운영 대시보드: 측정 계획만 문서화

## 구현한 항목

- REST API: 세션 생성, join, leave, 이벤트 수집/조회, 종료, 목록, timeline 복원, snapshot 생성
- 실시간 전송: STOMP topic broadcast
- 중복 방지: `(session_id, client_event_id)` unique key와 애플리케이션 레벨 사전 조회 (멱등성 보장)
- 순서 기준: 세션 row lock 후 서버 sequence 증가 (트랜잭션 일관성)
- 상태 복원: 이벤트를 `sequence_number` 순서로 replay하여 참여자 presence와 메시지 목록 재구성 (Event Sourcing)
- Snapshot: 현재 상태를 JSON으로 저장하는 수동 snapshot API

## 구현하지 않았거나 설계로 대체한 항목

- Projection 비동기 파이프라인, DLQ, 지수 백오프는 문서 설계로 대체
- 부하 테스트와 대시보드는 미구현, 측정 계획만 문서화
- 인증/인가는 과제 비목표로 제외
