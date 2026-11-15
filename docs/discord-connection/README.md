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
| `DISCORD_CLIENT_ID` | Discord Application ID |
| `DISCORD_CLIENT_SECRET` | OAuth Client Secret |
| `DISCORD_BOT_TOKEN` | 애플리케이션의 봇 토큰 |
| `DISCORD_REDIRECT_URI` | 등록된 OAuth callback 주소 |
| `DISCORD_GATEWAY_ENABLED` | `true`로 설정하면 Gateway Reaction 수신을 시작합니다. 기본값은 `false`입니다. |

`DISCORD_BOT_TOKEN`은 OAuth가 발급하는 사용자 Access Token과 다릅니다. 사용자 Access Token은 연결 시 사용자 ID와 해당 Guild의 멤버 여부를 확인하는 데만 사용하고 저장하지 않습니다. 봇 토큰은 설치 자격 증명으로 암호화해 보관합니다. 봇 토큰을 재발급하면 기존 설치의 자격 증명을 갱신해야 합니다.

## 연결 흐름

1. PICKIP Access Token으로 `GET /api/v1/platform-connections/discord/authorize`를 요청하고 응답의 `Location`으로 이동합니다.
2. Discord에서 봇 설치와 사용자 권한을 승인합니다. 서버는 일회용 `state`와 Discord의 `iss`를 검증합니다.
3. `GET /api/v1/platform-connections/discord/callback`에서 code를 교환합니다. 토큰 응답의 Guild ID, `/users/@me`의 사용자 ID, 해당 Guild의 사용자 멤버 정보, 봇의 Guild 접근을 확인합니다.
4. 성공하면 앱 callback으로 `provider=discord`와 `connectionId`만 전달합니다. 연결 목록에서 상태를 조회합니다.

같은 Discord 사용자·Guild 조합을 서로 다른 PICKIP 계정에 동시에 연결할 수 없습니다. 한 사용자가 연결을 해제해도 다른 사용자의 연결과 저장한 메시지는 유지됩니다. 마지막 사용자 연결을 해제하면 저장된 봇 토큰을 지웁니다. 이는 Discord 서버에서 봇을 제거하는 작업은 아닙니다.

실제 Discord 앱을 이용한 승인과 다중 사용자 동작은 아직 검증하지 못했습니다. 단위 및 통합 테스트는 모의 Discord 응답을 사용합니다.

## Reaction 수집

1. Discord 서버 연결 후 해당 연결의 Reaction Rule을 등록합니다. Unicode 이모지는 실제 문자(예: `✅`), 커스텀 이모지는 `custom:<이모지 ID>` 형식으로 지정합니다. [Rule API 예시](../../http/reaction-rules.http)를 참고합니다.
2. 서버 실행 환경에서 `DISCORD_GATEWAY_ENABLED=true`를 설정합니다. Gateway는 `GUILD_MESSAGE_REACTIONS` 이벤트를 구독합니다. DM Reaction은 처리하지 않습니다.
3. 연결한 Discord 사용자가 서버 메시지에 등록된 이모지를 누르면 PICKIP이 해당 메시지를 조회하고 저장합니다. 메시지 조회에는 봇의 `VIEW_CHANNEL`, `READ_MESSAGE_HISTORY` 권한이 필요합니다.

메시지 본문이 없는 첨부파일 전용 메시지와 본문 접근 권한이 없어 내용이 비어 있는 메시지는 현재 수집하지 않습니다. Reaction 제거는 저장된 메시지를 삭제하지 않습니다. Gateway 수신은 실행 중인 앱 프로세스에 의존합니다. DB 저장 실패 시 현재 수신 이벤트는 로그에 남지만 재시도 큐에 보관되지 않으며, 프로세스가 중단된 동안의 이벤트도 복구를 보장하지 않습니다. 운영 전 실제 Discord 앱에서 권한과 이벤트 전달을 검증해야 합니다.

[Discord OAuth2 문서](https://docs.discord.com/developers/topics/oauth2) · [Discord Gateway 이벤트 문서](https://docs.discord.com/developers/events/gateway-events) · [Discord 메시지 접근 문서](https://docs.discord.com/developers/resources/message)
