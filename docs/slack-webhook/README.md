# Slack Webhook 수신

Slack Events API의 `reaction_added` 이벤트를 검증하고 수집 대기 기록으로 저장합니다. 이후 메시지 조회 및 저장 과정은 [Slack 메시지 수집](../message-capture/README.md)을 참고하세요.

Slack 이벤트는 공통 `ReactionEvent`로 변환되어 [플랫폼 공통 수신함](../reaction-events/README.md)에 저장됩니다.

## Slack 앱 설정

1. Slack 앱의 Basic Information에서 Signing Secret을 확인해 `SLACK_SIGNING_SECRET` 환경변수로 설정합니다. 저장소에 커밋하지 않습니다.
2. Event Subscriptions를 켜고 Request URL에 공개 HTTPS 주소의 `/api/v1/webhooks/slack/events`를 등록합니다.
3. `reaction_added` 이벤트를 구독하고 `reactions:read` bot scope를 부여합니다. 새 scope를 적용하려면 Workspace에 앱을 재설치합니다.
4. Slack이 보내는 `url_verification` 요청의 서명을 검증한 후 challenge를 그대로 반환합니다.

서버는 `X-Slack-Request-Timestamp`가 현재 시각에서 5분 이내인지 확인하고, **원본 요청 본문**으로 HMAC-SHA256 서명을 검증합니다. 서명이 없거나 잘못된 요청은 `401 INVALID_SLACK_SIGNATURE`입니다. 유효한 요청만 이벤트로 해석합니다. Slack의 [요청 서명 검증 문서](https://docs.slack.dev/authentication/verifying-requests-from-slack/)를 따릅니다.

## 이벤트 처리

- `event_id`를 고유 키로 저장합니다. Slack 재전송을 받아도 같은 이벤트를 다시 분류하지 않습니다.
- `team_id`로 Workspace 설치를, `event.user`로 사용자 연결을 찾습니다. `authorizations.user_id`와 메시지 작성자 `item_user`는 수집 소유자가 아닙니다.
- 메시지 Reaction이며 해당 사용자의 규칙이 있으면 연결 ID와 카테고리를 수신함에 스냅샷으로 저장하고 `PENDING` 상태로 둡니다.
- DM과 그룹 DM은 수집하지 않습니다. 이벤트의 `channel_type` 또는 DM 채널 ID를 확인하고, 채널 유형이 모호한 경우 메시지 조회 단계에서 `conversations.info`의 대화 유형을 확인합니다.
- 연결이 `ERROR`라면 같은 규칙에 맞는 이벤트를 `WAITING_CONNECTION`으로 보관하고 OAuth 재연결 후 처리합니다.
- 파일 Reaction, 연결되지 않은 사용자, 등록되지 않은 Emoji, 비활성 연결 등의 이벤트는 `IGNORED`로 기록합니다. 나중에 규칙을 추가하더라도 같은 이벤트 재전송은 처리되지 않습니다.
- 이 요청 중에는 Slack API로 원본 메시지를 가져오지 않습니다. 별도 수집 작업이 `PENDING` 이벤트를 처리합니다.

현재 카테고리 선택 시점은 **이벤트가 서버에 처음 수신된 시점**입니다. Slack이 이벤트를 늦게 처음 전달하는 동안 규칙이 변경되면 Reaction 발생 시각의 과거 규칙과 다를 수 있습니다. 발생 시각 기준의 엄격한 규칙 적용에는 규칙 변경 이력과 이벤트 시각 관리가 추가로 필요합니다.

Slack은 Events API 요청에 3초 안에 2xx 응답을 기대하며 실패하면 재전송합니다. 데이터베이스 장애 등으로 수신 기록에 실패하면 서버가 2xx를 반환하지 않아 재전송할 수 있습니다. [Slack Events API 문서](https://docs.slack.dev/apis/events-api/)

## 테스트

`./gradlew clean test`는 PostgreSQL Testcontainers를 사용해 URL 검증, 서명 위조·오래된 요청 거부, 중복 방지, 사용자·규칙 매칭과 카테고리 스냅샷을 확인합니다. Docker Desktop이 실행되어 있어야 합니다.

[`http/slack-events.http`](../../http/slack-events.http)는 서명 헤더를 채워 수동 호출할 때의 요청 형식입니다. 실제 Slack 앱 연결에는 공개 HTTPS 주소가 필요합니다.
