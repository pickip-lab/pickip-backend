# Discord 서버 연결

PICKIP 계정에 Discord 서버(Guild)와 Discord 사용자 계정을 연결합니다. Gateway를 켜고 Reaction Rule을 등록하면 본인 Discord 계정이 누른 Reaction의 메시지 본문을 수집합니다. 연결 상태 `CONNECTED`는 OAuth와 봇 접근 검증을 통과했다는 뜻입니다.

## Discord 앱 설정

1. Discord Developer Portal에서 애플리케이션을 만들고 Application ID, Client Secret, Bot Token을 준비합니다. 토큰과 Secret은 저장소에 커밋하지 않습니다.
2. OAuth2 Redirects에 `DISCORD_REDIRECT_URI`와 정확히 같은 주소를 등록합니다.
3. Bot 설정에서 **Require OAuth2 Code Grant**를 켭니다. 이 설정으로 토큰 교환 응답에 승인된 Guild 정보가 포함되어야 연결을 완료합니다.
4. 연결 승인에는 `bot identify guilds.members.read` scope를 요청합니다. 봇에는 `VIEW_CHANNEL`과 `READ_MESSAGE_HISTORY` 권한을 요청합니다. 서버별 채널 접근 권한은 Discord에서 별도로 관리됩니다.
5. Developer Portal에서 **Message Content Intent**를 활성화합니다. Discord가 이를 요구하는 앱은 승인도 받아야 합니다. 이 설정 없이 메시지 본문이 비어 있으면 PICKIP은 불완전한 메시지를 저장하지 않고 `DISCORD_EMPTY_MESSAGE_CONTENT`로 실패 처리합니다.
6. 봇이 수집 대상 채널을 볼 수 있고 메시지 기록을 읽을 수 있는지 확인합니다. 서버 권한과 채널별 권한을 모두 확인합니다.

| 환경변수 | 설명 |
|---|---|
| `DISCORD_ENABLED` | Discord 연결 기능 활성화. 기본값 `false`; 활성화하면 아래 앱 자격 증명이 필수입니다. |
| `DISCORD_CLIENT_ID` | Discord Application ID |
| `DISCORD_CLIENT_SECRET` | OAuth Client Secret |
| `DISCORD_BOT_TOKEN` | 애플리케이션의 봇 토큰 |
| `DISCORD_REDIRECT_URI` | 등록된 OAuth callback 주소 |
| `DISCORD_GATEWAY_ENABLED` | `true`로 설정하면 Gateway Reaction 수신을 시작합니다. 기본값은 `false`입니다. |
| `DISCORD_GATEWAY_RETRY_CAPACITY` | Gateway 수신 이벤트의 메모리 처리·재시도 대기열 최대 건수. 기본값은 `1000`입니다. |
| `DISCORD_GATEWAY_RETRY_INITIAL_DELAY` | 첫 재시도 간격. 기본값은 `5s`입니다. |
| `DISCORD_GATEWAY_RETRY_MAX_DELAY` | 지수 백오프의 최대 간격. 기본값은 `1m`입니다. |

`DISCORD_BOT_TOKEN`은 OAuth가 발급하는 사용자 Access Token과 다릅니다. 사용자 Access Token은 연결 시 사용자 ID와 해당 Guild의 멤버 여부를 확인하는 데만 사용하고 저장하지 않습니다. 봇 토큰은 설치 자격 증명으로 암호화해 보관합니다. 봇 토큰을 재발급하면 기존 설치의 자격 증명을 갱신해야 합니다.

## 연결 흐름

1. PICKIP Access Token으로 `GET /api/v1/platform-connections/discord/authorize`를 요청하고 응답의 `Location`으로 이동합니다.
2. Discord에서 봇 설치와 사용자 권한을 승인합니다. 서버는 일회용 `state`와 Discord의 `iss`를 검증합니다.
3. `GET /api/v1/platform-connections/discord/callback`에서 code를 교환합니다. 토큰 응답의 Guild ID, `/users/@me`의 사용자 ID, 해당 Guild의 사용자 멤버 정보, 봇의 Guild 접근을 확인합니다.
   Discord는 토큰의 scope에 `bot`을 반환하지 않으므로 사용자 scope인 `identify`, `guilds.members.read`를 검증하고 봇 설치는 Guild 응답과 봇의 실제 접근 권한으로 확인합니다.
4. 성공하면 앱 callback으로 `provider=discord`와 `connectionId`만 전달합니다. 연결 목록에서 상태를 조회합니다.

같은 Discord 사용자·Guild 조합을 서로 다른 PICKIP 계정에 동시에 연결할 수 없습니다. 한 사용자가 연결을 해제해도 다른 사용자의 연결과 저장한 메시지는 유지됩니다. 마지막 사용자 연결을 해제하면 저장된 봇 토큰을 지웁니다. 이는 Discord 서버에서 봇을 제거하는 작업은 아닙니다.

웹과 앱의 Discord 연결 버튼은 공용 브라우저 화면으로 이동합니다. 서버 관리자는 새 서버에 봇을 설치할 수 있고, 일반 멤버는 **이미 설치된 서버 연결**을 선택할 수 있습니다.

### 일반 멤버 연결

1. PICKIP에 로그인한 사용자가 웹 또는 앱의 Discord 연결을 시작합니다.
2. 이미 설치된 서버 연결을 선택하면 `identify guilds` scope만 있는 Discord OAuth로 이동합니다. Discord 서버 관리 권한은 필요하지 않습니다.
3. 서버는 OAuth 사용자 ID 및 해당 사용자의 Guild 목록을 조회합니다. PICKIP에 설치 기록이 있는 Guild만 선택 목록에 표시합니다. 사용자 Access Token과 Refresh Token은 저장하지 않습니다.
4. 사용자가 Guild를 선택하면 현재 봇의 Guild 접근 및 해당 사용자의 멤버십을 Discord API로 재확인합니다. 성공하면 같은 설치의 자격 증명을 재사용하고 사용자별 연결을 저장합니다.
5. 웹 또는 앱의 기존 callback으로 복귀합니다. 연결과 저장한 메시지, 수집 규칙은 PICKIP 사용자마다 관리합니다.

서버 선택 과정에 사용하는 일회용 티켓은 URL fragment와 POST 본문으로 전달하며, DB에는 해시를 보관합니다. 각 단계에서 티켓을 교체하고 10분 이내에 처리해야 합니다. 일반 멤버의 선택이 완료되면 임시 Guild 목록 및 Discord 사용자 ID를 제거합니다. 봇이 제거된 서버, OAuth 승인 이후 탈퇴한 사용자, 다른 PICKIP 계정에 연결된 Discord 사용자는 연결할 수 없습니다.

| 브라우저 연동 API | 역할 |
|---|---|
| `POST /api/v1/platform-connections/discord/web/authorize` | 웹 인증 요청 시작 |
| `POST /api/v1/platform-connections/discord/app/authorize` | 앱 인증 요청 시작 |
| `POST /api/v1/platform-connections/discord/flow/authorize` | 일회용 티켓으로 설치 또는 멤버 OAuth 시작 |
| `POST /api/v1/platform-connections/discord/flow/guilds` | 멤버 OAuth를 완료한 사용자의 선택 가능한 Guild 조회 |
| `POST /api/v1/platform-connections/discord/flow/connect` | 선택한 Guild의 사용자 연결 |
| `POST /api/v1/platform-connections/discord/flow/cancel` | 인증 시작 또는 서버 선택 취소 |

기존 `GET /api/v1/platform-connections/discord/authorize`는 봇 설치 OAuth 흐름을 유지합니다.

## Reaction 수집

1. Discord 서버 연결 후 해당 연결의 Reaction Rule을 등록합니다. Unicode 이모지는 실제 문자(예: `✅`), 커스텀 이모지는 `custom:<이모지 ID>` 형식으로 지정합니다. [Rule API 예시](../../http/reaction-rules.http)를 참고합니다.
2. 서버 실행 환경에서 `DISCORD_ENABLED=true`와 `DISCORD_GATEWAY_ENABLED=true`를 설정합니다. Gateway는 `GUILD_MESSAGE_REACTIONS` 이벤트를 구독합니다. DM Reaction은 처리하지 않습니다.
3. 연결한 Discord 사용자가 서버 메시지에 등록된 이모지를 누르면 PICKIP이 해당 메시지를 조회하고 저장합니다. 메시지 조회에는 봇의 `VIEW_CHANNEL`, `READ_MESSAGE_HISTORY` 권한이 필요합니다.

메시지 본문이 없는 첨부파일 전용 메시지와 본문 접근 권한이 없어 내용이 비어 있는 메시지는 현재 수집하지 않습니다. Reaction 제거는 저장된 메시지를 삭제하지 않습니다.

## 운영 검증 (2026-12-23)

운영 Discord 앱과 GCP 백엔드에서 테스트 Guild를 사용해 다음 동작을 확인했습니다.

| 항목 | 결과 |
|---|---|
| 웹 OAuth 승인 및 PICKIP 복귀 | 정상 연결 |
| 봇의 테스트 채널 메시지 본문 조회 | 성공 |
| Discord의 `📌` Reaction 수신 및 `BOOKMARK` 규칙 적용 | `CAPTURED` 이벤트 1건, 저장 메시지 1건 |
| 웹 보관함 및 원본 메시지 링크 | 정상 표시 |
| Android 0.1.0 (에뮬레이터) 보관함 및 메시지 상세 | 정상 표시 |

운영 검증에서 발견한 OAuth scope 호환성 문제는 [PR #32](https://github.com/pickip-lab/pickip-backend/pull/32)에서 수정했습니다. 당시 실제 다중 사용자 연결, Android OAuth 승인, Gateway 강제 연결 끊김 후 재연결은 검증하지 않았습니다.

### 일반 멤버 연결 검증 (2026-12-24)

| 항목 | 결과 |
|---|---|
| 운영 웹의 멤버 전용 OAuth (`identify guilds`) | 정상 승인 |
| 사용자 소속 서버와 PICKIP 설치 기록의 교집합 표시 | 정상 표시 및 서버 선택 성공 |
| 선택한 서버의 현재 멤버십·봇 접근 검증 후 연결 | `CONNECTED` 상태 확인 |
| 동일 사용자 재연결 시 공유 설치 보존 | 설치 ID·연결 시각과 사용자 연결 ID 유지 |
| 기존 수집 규칙 및 보관함 메시지 | 각 1건 유지 |
| 일회용 멤버 연결 시도 | 소비 완료 및 임시 사용자·Guild 정보 제거 |
| 기존 Android 0.1.0 에뮬레이터 | 공용 연결 화면 표시, 취소 후 앱 복귀 성공 |
| 자동화 테스트 | 두 PICKIP 사용자 설치 공유, 사용자별 Reaction Rule 적용, 설치 자격 증명 유지 및 티켓 재사용 거절 |

실제 OAuth 승인은 기존 서버 관리자 계정에서 멤버 전용 경로로 검증했습니다. 서버 관리 권한이 없는 별도의 실계정 및 Android에서 멤버 OAuth를 끝까지 승인하는 동작은 추가 검증이 필요합니다. [백엔드 PR #34](https://github.com/pickip-lab/pickip-backend/pull/34) · [웹 PR #14](https://github.com/pickip-lab/pickip-web/pull/14)

## Gateway 운영 상태와 재시도

`GET /actuator/health`는 Gateway가 활성화된 경우 연결이 끊어졌거나 재시도 대기열이 가득 찼거나 이벤트가 한 번이라도 버려졌으면 `DOWN`을 반환합니다. Gateway를 비활성화한 환경은 Discord 상태 때문에 비정상이 되지 않습니다. 인증된 요청의 헬스 세부 정보에서 `discordGateway`의 연결 상태, 재시도 대기 건수·용량, 복구 건수, 버린 건수를 볼 수 있습니다. 세부 정보 조회 경로인 `/actuator/health/discordGateway`에는 인증이 필요합니다.

Gateway 수신 스레드는 이벤트 정보를 메모리 대기열로 넘기고 별도 작업자가 DB에 저장합니다. 실패한 이벤트는 원래 이벤트 ID로 재시도합니다. 정상 종료 시 진행 중인 저장을 최대 2초 기다립니다. 대기열은 메모리에만 있고 한도를 넘은 이벤트는 오류 로그와 버린 건수에 기록됩니다. 프로세스가 중단되면 대기 중인 이벤트와 중단 중 발생한 이벤트의 복구를 보장하지 않습니다. `retryDropped`가 증가하면 헬스 상태는 재시작 전까지 `DOWN`으로 유지됩니다.

현재 중복 판단에 사용하는 Gateway 세션 키는 프로세스마다 다릅니다. 여러 서버 인스턴스를 실행한다면 `DISCORD_GATEWAY_ENABLED=true`는 한 인스턴스에만 설정해야 합니다. 여러 Gateway 수신 인스턴스를 동시에 운영하려면 인스턴스 간 중복 제거와 수신 소유권 조정이 먼저 필요합니다.

[Discord OAuth2 문서](https://docs.discord.com/developers/topics/oauth2) · [Discord Gateway 이벤트 문서](https://docs.discord.com/developers/events/gateway-events) · [Discord 메시지 접근 문서](https://docs.discord.com/developers/resources/message)
