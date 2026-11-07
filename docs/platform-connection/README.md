# Slack 플랫폼 연결

PICKIP 사용자 계정에 Slack Workspace를 연결합니다. 로그인에 쓰는 Kakao OAuth와 별개의 OAuth 설치 흐름입니다.

## 설정

Slack 앱의 OAuth & Permissions에서 서버 callback 주소를 Redirect URL로 등록합니다. Slack은 HTTPS Redirect URL을 요구하므로 로컬 개발에서는 HTTPS 터널의 공개 주소를 `SLACK_REDIRECT_URI`에 설정합니다. `https://example.invalid/...`는 실행용 임시 값이며 실제 Slack 연결에는 사용할 수 없습니다. Slack 앱에 `reactions:read`, `channels:history`, `groups:history` bot scope를 설정합니다. Event Subscriptions 설정은 [Slack Webhook 문서](../slack-webhook/README.md)를 참고합니다.

| 환경변수 | 설명 |
|---|---|
| `SLACK_CLIENT_ID` | Slack 앱 Client ID |
| `SLACK_CLIENT_SECRET` | Slack 앱 Client Secret |
| `SLACK_REDIRECT_URI` | Slack OAuth callback. Slack 앱 설정과 일치해야 함 |
| `PLATFORM_CREDENTIAL_KEY` | AES-256-GCM 키. `openssl rand -base64 32`로 생성 |
| `PLATFORM_APP_REDIRECT_URI` | 연결 완료 후 이동할 앱 주소. 기본값 `pickip://platform/callback` |

설정값은 셸 또는 IDE 환경변수로 전달합니다. `.env.example`은 예시이며 Spring Boot가 `.env` 파일을 자동으로 읽지는 않습니다. 운영 환경에서는 로컬 기본 키와 placeholder Client ID/Secret을 사용하지 않습니다. 암호화 키를 교체하려면 기존 연결의 자격 증명 재암호화 또는 재연결이 필요합니다.

## 흐름

1. 앱이 PICKIP Access Token으로 `GET /api/v1/platform-connections/slack/authorize`를 요청합니다.
2. 서버가 10분 유효한 일회용 state를 저장하고 Slack 설치 화면으로 302 이동시킵니다.
3. Slack이 공개 callback에 `code`와 `state`를 전달합니다.
4. 서버가 state를 검증하고 `oauth.v2.access`로 code를 교환합니다.
5. `team.id`의 Workspace 설치에는 암호화한 bot token을 한 번 저장하고, `authed_user.id`는 PICKIP 사용자별 연결에 저장합니다.
6. 앱 callback URI로 `provider`와 `connectionId`만 전달합니다. 앱은 목록 API로 상태를 조회합니다.

동일 PICKIP 사용자가 동일 Workspace를 다시 설치하면 기존 연결 정보를 갱신합니다. 같은 Workspace를 서로 다른 PICKIP 사용자가 연결할 수도 있습니다. 한 Slack 사용자 ID는 같은 Workspace에서 동시에 하나의 PICKIP 계정에만 연결됩니다. 사용자 연결 해제는 그 사용자의 수집만 중단하며, 마지막 연결이 해제되면 로컬 bot token을 지웁니다. Slack 앱 전체 설치나 Workspace의 다른 사용자 연결은 해제하지 않습니다.

## API

| Method | Endpoint | 인증 | 설명 |
|---|---|---|---|
| `GET` | `/api/v1/platform-connections/slack/authorize` | Bearer | Slack 설치 시작 |
| `GET` | `/api/v1/platform-connections/slack/callback` | Public + state | Slack OAuth callback |
| `GET` | `/api/v1/platform-connections` | Bearer | 내 연결 목록 |
| `DELETE` | `/api/v1/platform-connections/{id}` | Bearer | 내 연결 해제 |

연결 목록에는 자격 증명과 외부 사용자 ID를 반환하지 않습니다. 다른 사용자의 연결 ID로 해제 요청을 하면 `404`입니다. 이미 해제한 연결의 재해제는 `204`입니다. `http/platform-connection.http`에 요청 예시가 있습니다.

## 범위와 후속 작업

현재는 일반 Slack Workspace 설치만 지원합니다. Enterprise 조직 전체 설치는 `is_enterprise_install`을 거부합니다. Slack bot token의 메시지 조회 범위는 앱이 접근 가능한 대화로 제한됩니다. Reaction Rule과 Events API Webhook, 메시지 수집은 후속 PR에서 구현합니다. 향후 Discord 또는 Mattermost는 `PlatformOAuthClient` 구현체와 별도 callback을 추가하고 공통 연결 서비스를 재사용합니다.

[Slack OAuth 설치 문서](https://docs.slack.dev/authentication/installing-with-oauth/) · [Slack reaction_added 문서](https://docs.slack.dev/reference/events/reaction_added/)
