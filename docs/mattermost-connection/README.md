# Mattermost 서버 연결

PICKIP은 운영자가 설정한 Mattermost 서버 **한 곳**에 사용자 계정을 연결합니다. OAuth 승인, 사용자 식별, 봇 자격 증명 검증, Reaction 수신 및 게시글 수집을 지원합니다.

## 서버와 PICKIP 설정

1. Mattermost 관리자에게 OAuth 2.0 Service Provider와 봇 계정·Personal Access Token 사용을 활성화해 달라고 요청합니다.
2. 해당 Mattermost 서버에 PICKIP을 **confidential OAuth 앱**으로 등록하고 callback 주소를 `MATTERMOST_REDIRECT_URI`와 동일하게 설정합니다.
3. 수집에 사용할 봇 계정을 만들고 필요한 채널에 참여시킨 뒤 Personal Access Token을 발급합니다. 관리자 개인 계정의 토큰은 사용하지 않습니다.
4. PICKIP 실행 환경에 다음 값을 설정합니다. 실제 서버 URL에는 HTTPS가 필요하며, 로컬 테스트용 loopback HTTP만 허용합니다.

| 환경변수 | 설명 |
|---|---|
| `MATTERMOST_ENABLED` | Mattermost 연결 기능 활성화. 기본값 `false`; 활성화하면 아래 서버·OAuth·봇 설정이 필수입니다. |
| `MATTERMOST_SERVER_URL` | OAuth 앱을 등록한 Mattermost 서버의 기본 URL |
| `MATTERMOST_CLIENT_ID` | 해당 서버의 OAuth 앱 Client ID |
| `MATTERMOST_CLIENT_SECRET` | 해당 서버의 OAuth 앱 Client Secret |
| `MATTERMOST_BOT_TOKEN` | 봇 계정의 Personal Access Token |
| `MATTERMOST_REDIRECT_URI` | OAuth 앱에 등록한 PICKIP callback 주소 |
| `MATTERMOST_WEBSOCKET_ENABLED` | Reaction 실시간 수신 활성화. 기본값 `false` |
| `MATTERMOST_RETRY_CAPACITY` | DB 저장 재시도 대기열 크기. 기본값 `1000` |
| `MATTERMOST_RETRY_INITIAL_DELAY` | 최초 DB 재시도 간격. 기본값 `5s` |
| `MATTERMOST_RETRY_MAX_DELAY` | DB 재시도 최대 간격. 기본값 `1m` |

서버마다 OAuth 앱 등록과 Client ID·Secret이 다릅니다. 현재 구현은 서버 URL을 사용자 입력으로 받지 않고 실행 환경에서 하나로 고정합니다. 여러 Mattermost 서버 지원에는 서버별 OAuth 설정과 자격 증명 관리가 별도로 필요합니다.

## 연결 흐름

1. PICKIP Access Token으로 `GET /api/v1/platform-connections/mattermost/authorize`를 요청하고 응답의 `Location`으로 이동합니다.
2. Mattermost 사용자 승인 후 공개 callback `GET /api/v1/platform-connections/mattermost/callback`에 `code`와 `state`가 전달됩니다.
3. PICKIP이 일회용 `state`를 확인하고 code를 토큰으로 교환합니다. 사용자 토큰으로 `/api/v4/users/me`를 조회해 연결할 사람을 식별합니다.
4. 별도의 봇 Personal Access Token으로 같은 API를 조회해 활성 봇 계정인지 확인합니다. 사용자 OAuth 토큰은 저장하지 않으며 봇 토큰만 설치 자격 증명으로 암호화해 저장합니다.
5. 앱 callback으로 `provider=mattermost`와 `connectionId`를 전달합니다. 연결 목록에서 상태를 확인합니다.

서버 URL을 Workspace 식별자로 사용합니다. 동일한 Mattermost 사용자는 한 PICKIP 계정에만 연결할 수 있습니다. 여러 PICKIP 사용자의 연결은 같은 서버 설치 자격 증명을 공유하며, 마지막 사용자가 연결을 해제하면 저장된 토큰을 지웁니다. 이 작업은 Mattermost 서버의 토큰을 폐기하지 않습니다.

## Reaction 수집

1. 봇 계정을 수집할 공개·비공개 채널에 참여시킵니다. 봇은 해당 채널의 게시글을 읽을 수 있어야 합니다.
2. 사용자 연결에 Reaction Rule을 등록합니다. Mattermost의 `emoji_name`을 사용하며 `white_check_mark`처럼 콜론 없이 입력합니다.
3. `MATTERMOST_ENABLED=true`와 `MATTERMOST_WEBSOCKET_ENABLED=true`로 실행합니다. PICKIP은 봇 토큰으로 `/api/v4/websocket`에 연결하여 `reaction_added` 이벤트를 수신합니다.
4. 이벤트의 사용자·이모지·채널·게시글 ID를 규칙과 대조한 뒤, 봇 토큰으로 게시글, 채널, 작성자, 팀을 조회합니다. 채널 유형이 공개(`O`) 또는 비공개(`P`)일 때만 메시지를 저장합니다. DM(`D`)과 그룹 DM(`G`)은 저장하지 않습니다.

동일한 Reaction은 서버 주소·사용자·게시글·이모지·생성 시각으로 만든 이벤트 ID를 통해 한 번 처리합니다. WebSocket 연결이 끊기면 1초부터 최대 60초까지 간격을 늘리며 재연결하고, 주기적으로 ping/pong을 확인합니다. DB 저장 실패는 메모리 대기열에서 재시도하고 정상 종료 시 진행 중인 저장을 최대 2초 기다립니다. 형식이 잘못된 Reaction 이벤트는 내용 없이 경고 로그와 `invalidEvents` 건수로 기록합니다. 대기열이 가득 차거나 PICKIP이 중단된 동안의 이벤트는 자동 재생되지 않으므로, 운영 환경에서는 `/actuator/health`의 `mattermostWebSocket` 상태와 `retryDropped`를 모니터링해야 합니다. 이벤트가 한 번이라도 버려지거나 형식 오류가 발생하면 재시작 전까지 헬스 상태는 `DOWN`입니다.

게시글 API에서 봇 토큰 무효가 확인되면 설치 연결을 오류 상태로 두고 재연결을 기다립니다. 채널 접근 거부, 삭제된 게시글, 지원하지 않는 채널 유형은 해당 이벤트만 실패 처리합니다. 저장된 메시지에는 게시글 본문과 작성자·채널 정보, 팀 경로를 포함한 permalink를 기록합니다.

실제 Mattermost 서버를 사용한 OAuth 승인, WebSocket 권한, 게시글 조회는 아직 검증하지 못했습니다. 테스트는 로컬 모의 WebSocket·HTTP 응답과 임시 PostgreSQL을 사용합니다.

[Mattermost OAuth2 문서](https://docs.mattermost.com/developers/integrate/apps/authentication/oauth2) · [Personal Access Token 문서](https://docs.mattermost.com/developers/integrate/reference/personal-access-token) · [WebSocket API 문서](https://docs.mattermost.com/api/reference/mattermost-api) · [게시글 조회 API](https://docs.mattermost.com/api/reference/get-post)
