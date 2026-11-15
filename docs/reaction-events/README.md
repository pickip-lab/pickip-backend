# 플랫폼 공통 Reaction 이벤트

플랫폼의 Webhook 어댑터는 요청을 인증하고 플랫폼별 형식을 `ReactionEvent`로 변환합니다. 공통 서비스는 플랫폼·Workspace·Reaction 사용자에 해당하는 연결과 규칙을 찾고, 수집 작업이 처리할 카테고리를 이벤트 수신 시점에 기록합니다. 현재 실제 Webhook 어댑터와 메시지 조회 구현체는 Slack만 제공됩니다.

## 이벤트 수신함

`reaction_events`는 `provider`와 `external_event_id` 조합으로 중복 전달을 구분합니다. 같은 외부 이벤트 ID를 서로 다른 플랫폼이 사용해도 충돌하지 않습니다. 규칙이나 연결이 없는 이벤트도 `IGNORED`로 기록하여 재전송 시 다시 분류하지 않습니다.

기존 `slack_reaction_events` 데이터는 V10 마이그레이션에서 같은 ID·상태를 유지한 채 `reaction_events`로 옮기며, 모든 기존 행의 `provider`는 `SLACK`이 됩니다. 테이블 사이에 물리적인 Foreign Key는 두지 않습니다.

메시지 Reaction이 규칙에 맞으면 `PENDING`으로 저장합니다. 연결 오류 중에는 `WAITING_CONNECTION`으로 두었다가 재인증 후 처리합니다. 수집 작업은 이벤트의 `provider`로 연결과 설치를 검증하고 해당 `MessageSource` 구현체를 선택합니다. 메시지 삭제와 연결 해제에 따른 대기 이벤트 정리도 모든 플랫폼에 동일하게 적용합니다.

현재 DB의 `message_ts` 컬럼과 메시지 조회 API의 `messageTs` 필드 이름은 Slack에서 시작한 기존 계약입니다. 공통 이벤트 모델에서는 이를 플랫폼의 메시지 식별자인 `messageId`로 다룹니다. 향후 공개 API 필드 이름 변경은 별도 호환성 정책과 함께 진행해야 합니다.

Discord 서버 OAuth 연결은 구현했지만, Reaction은 HTTP Webhook이 아닌 Gateway에서 받으므로 이벤트 수신과 메시지 조회 구현체가 아직 필요합니다. 플랫폼별 이벤트 변환·이모지 정규화도 추가해야 합니다.
