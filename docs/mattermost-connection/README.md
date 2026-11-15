# Mattermost 서버 연결

PICKIP은 운영자가 설정한 Mattermost 서버 **한 곳**에 사용자 계정을 연결합니다. 이 PR은 OAuth 승인, 사용자 식별, 봇 자격 증명 검증 및 연결 상태 관리까지 지원합니다. Reaction 수신과 메시지 조회는 다음 단계에서 추가합니다.

## 서버와 PICKIP 설정

1. Mattermost 관리자에게 OAuth 2.0 Service Provider와 봇 계정·Personal Access Token 사용을 활성화해 달라고 요청합니다.
2. 해당 Mattermost 서버에 PICKIP을 **confidential OAuth 앱**으로 등록하고 callback 주소를 `MATTERMOST_REDIRECT_URI`와 동일하게 설정합니다.
3. 수집에 사용할 봇 계정을 만들고 필요한 채널에 참여시킨 뒤 Personal Access Token을 발급합니다. 관리자 개인 계정의 토큰은 사용하지 않습니다.
4. PICKIP 실행 환경에 다음 값을 설정합니다. 실제 서버 URL에는 HTTPS가 필요하며, 로컬 테스트용 loopback HTTP만 허용합니다.

| 환경변수 | 설명 |
|---|---|
| `MATTERMOST_SERVER_URL` | OAuth 앱을 등록한 Mattermost 서버의 기본 URL |
| `MATTERMOST_CLIENT_ID` | 해당 서버의 OAuth 앱 Client ID |
| `MATTERMOST_CLIENT_SECRET` | 해당 서버의 OAuth 앱 Client Secret |
| `MATTERMOST_BOT_TOKEN` | 봇 계정의 Personal Access Token |
| `MATTERMOST_REDIRECT_URI` | OAuth 앱에 등록한 PICKIP callback 주소 |

서버마다 OAuth 앱 등록과 Client ID·Secret이 다릅니다. 현재 구현은 서버 URL을 사용자 입력으로 받지 않고 실행 환경에서 하나로 고정합니다. 여러 Mattermost 서버 지원에는 서버별 OAuth 설정과 자격 증명 관리가 별도로 필요합니다.

## 연결 흐름

1. PICKIP Access Token으로 `GET /api/v1/platform-connections/mattermost/authorize`를 요청하고 응답의 `Location`으로 이동합니다.
2. Mattermost 사용자 승인 후 공개 callback `GET /api/v1/platform-connections/mattermost/callback`에 `code`와 `state`가 전달됩니다.
3. PICKIP이 일회용 `state`를 확인하고 code를 토큰으로 교환합니다. 사용자 토큰으로 `/api/v4/users/me`를 조회해 연결할 사람을 식별합니다.
4. 별도의 봇 Personal Access Token으로 같은 API를 조회해 활성 봇 계정인지 확인합니다. 사용자 OAuth 토큰은 저장하지 않으며 봇 토큰만 설치 자격 증명으로 암호화해 저장합니다.
5. 앱 callback으로 `provider=mattermost`와 `connectionId`를 전달합니다. 연결 목록에서 상태를 확인합니다.

서버 URL을 Workspace 식별자로 사용합니다. 동일한 Mattermost 사용자는 한 PICKIP 계정에만 연결할 수 있습니다. 여러 PICKIP 사용자의 연결은 같은 서버 설치 자격 증명을 공유하며, 마지막 사용자가 연결을 해제하면 저장된 토큰을 지웁니다. 이 작업은 Mattermost 서버의 토큰을 폐기하지 않습니다.

실제 Mattermost 서버를 사용한 승인과 봇 권한은 아직 검증하지 못했습니다. 테스트는 로컬 모의 HTTP 응답과 임시 PostgreSQL을 사용합니다.

[Mattermost OAuth2 문서](https://docs.mattermost.com/developers/integrate/apps/authentication/oauth2) · [Personal Access Token 문서](https://docs.mattermost.com/developers/integrate/reference/personal-access-token)
