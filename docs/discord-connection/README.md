# Discord 서버 연결

PICKIP 계정에 Discord 서버(Guild)와 Discord 사용자 계정을 연결합니다. **이 PR에서는 연결만 지원합니다.** Discord Reaction 수신과 메시지 수집에는 별도 Gateway 연결 및 메시지 조회 구현이 필요합니다. 연결 상태 `CONNECTED`는 OAuth와 봇 접근 검증을 통과했다는 뜻입니다.

## Discord 앱 설정

1. Discord Developer Portal에서 애플리케이션을 만들고 Application ID, Client Secret, Bot Token을 준비합니다. 토큰과 Secret은 저장소에 커밋하지 않습니다.
2. OAuth2 Redirects에 `DISCORD_REDIRECT_URI`와 정확히 같은 주소를 등록합니다.
3. Bot 설정에서 **Require OAuth2 Code Grant**를 켭니다. 이 설정으로 토큰 교환 응답에 승인된 Guild 정보가 포함되어야 연결을 완료합니다.
4. 연결 승인에는 `bot identify guilds.members.read` scope를 요청합니다. 봇에는 `VIEW_CHANNEL`과 `READ_MESSAGE_HISTORY` 권한을 요청합니다. 서버별 채널 접근 권한은 Discord에서 별도로 관리됩니다.
5. 향후 메시지 본문 수집을 활성화하려면 Discord의 Message Content Intent 요건을 확인해야 합니다.

| 환경변수 | 설명 |
|---|---|
| `DISCORD_CLIENT_ID` | Discord Application ID |
| `DISCORD_CLIENT_SECRET` | OAuth Client Secret |
| `DISCORD_BOT_TOKEN` | 애플리케이션의 봇 토큰 |
| `DISCORD_REDIRECT_URI` | 등록된 OAuth callback 주소 |

`DISCORD_BOT_TOKEN`은 OAuth가 발급하는 사용자 Access Token과 다릅니다. 사용자 Access Token은 연결 시 사용자 ID와 해당 Guild의 멤버 여부를 확인하는 데만 사용하고 저장하지 않습니다. 봇 토큰은 설치 자격 증명으로 암호화해 보관합니다. 봇 토큰을 재발급하면 기존 설치의 자격 증명을 갱신해야 합니다.

## 연결 흐름

1. PICKIP Access Token으로 `GET /api/v1/platform-connections/discord/authorize`를 요청하고 응답의 `Location`으로 이동합니다.
2. Discord에서 봇 설치와 사용자 권한을 승인합니다. 서버는 일회용 `state`와 Discord의 `iss`를 검증합니다.
3. `GET /api/v1/platform-connections/discord/callback`에서 code를 교환합니다. 토큰 응답의 Guild ID, `/users/@me`의 사용자 ID, 해당 Guild의 사용자 멤버 정보, 봇의 Guild 접근을 확인합니다.
4. 성공하면 앱 callback으로 `provider=discord`와 `connectionId`만 전달합니다. 연결 목록에서 상태를 조회합니다.

같은 Discord 사용자·Guild 조합을 서로 다른 PICKIP 계정에 동시에 연결할 수 없습니다. 한 사용자가 연결을 해제해도 다른 사용자의 연결과 저장한 메시지는 유지됩니다. 마지막 사용자 연결을 해제하면 저장된 봇 토큰을 지웁니다. 이는 Discord 서버에서 봇을 제거하는 작업은 아닙니다.

실제 Discord 앱을 이용한 승인과 다중 사용자 동작은 아직 검증하지 못했습니다. 단위 및 통합 테스트는 모의 Discord 응답을 사용합니다.

[Discord OAuth2 문서](https://docs.discord.com/developers/topics/oauth2) · [Discord Gateway 이벤트 문서](https://docs.discord.com/developers/events/gateway-events) · [Discord 메시지 접근 문서](https://docs.discord.com/developers/resources/message)
