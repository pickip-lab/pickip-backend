# ADR-003: Discord Reaction은 Gateway로 받고 Guild 연결은 사용자 승인과 봇 접근을 함께 확인한다

## Status

Accepted (2026-12-23)

## Date

2026-11-15

## Context

PICKIP의 Slack 어댑터는 서명된 HTTP `reaction_added` Webhook을 수신한다. Discord의 `MESSAGE_REACTION_ADD`는 Gateway Dispatch 이벤트이며, Discord Webhook Events에 같은 수신 방식이 없다. Slack Webhook 코드를 이름만 바꾸어 재사용하면 Discord Reaction을 받을 수 없다.

또한 Discord의 OAuth 사용자 Access Token과 봇 토큰은 역할이 다르다. 사용자 토큰은 승인한 사람을 식별하고 Guild 멤버 여부를 확인하는 데 사용한다. Gateway와 메시지 조회에는 애플리케이션의 봇 토큰이 필요하다. OAuth callback의 `guild_id`만 신뢰하면 실제 봇 설치와 사용자 소속을 확인하지 못한다.

## Decision

- Discord 승인에는 `bot identify guilds.members.read`를 요청하고, Bot 설정의 **Require OAuth2 Code Grant**를 사용한다. 토큰 교환 응답의 Guild를 연결 대상으로 삼는다.
- Discord의 `iss`와 PICKIP의 일회용 `state`를 확인한다. 사용자 토큰으로 `/users/@me`와 선택한 Guild의 멤버 정보를 확인하고, 봇 토큰으로 Guild 접근을 확인한 뒤 연결을 저장한다.
- 사용자 Access Token과 Refresh Token은 저장하지 않는다. `PlatformInstallation`에는 봇 토큰을 암호화해 저장하고 `PlatformConnection`에는 사용자별 Discord ID를 둔다. 현재 모델에서는 동일한 애플리케이션 봇 토큰이 연결된 Guild 설치마다 암호화되어 저장된다.
- Reaction 수신은 Gateway 클라이언트로 구현한다. Gateway Dispatch를 공통 `ReactionEvent`로 변환해 기존 수집 흐름에 전달한다. 메시지 본문 조회에는 봇 권한과 Message Content Intent가 필요하다.

## Alternatives

1. **Discord Webhook Events로 Reaction 수신:** Discord가 `MESSAGE_REACTION_ADD`를 Gateway 이벤트로 제공하므로 채택할 수 없다.
2. **사용자 OAuth 토큰으로 메시지 수집:** 현재 이벤트 수신과 메시지 조회의 봇 권한 모델에 맞지 않고, 만료·갱신·사용자별 토큰 관리가 추가된다.
3. **Callback의 `guild_id`만으로 연결:** 쿼리 값은 관계의 단서일 뿐이다. OAuth 토큰 응답의 Guild와 사용자 멤버 정보, 봇 접근을 실제로 확인한다.

## Consequences

- Discord 연결은 Slack과 같은 설치·사용자 연결·규칙 모델을 재사용할 수 있다.
- Guild마다 동일 봇 토큰을 암호화해 저장하므로 토큰 재발급 시 해당 Guild들의 재연결 또는 자격 증명 갱신이 필요하다. 설치 수가 커지면 앱 단위 자격 증명 분리를 재검토한다.
- Gateway는 장기 WebSocket 연결, heartbeat, 재연결과 resume, 이벤트 순서 및 중복 처리가 필요하다. 이 운영 방식은 Slack HTTP Webhook과 별도로 설계한다.
- 현재 Gateway 연결은 앱 프로세스 단위로 작동한다. DB 저장이 실패하면 제한된 메모리 대기열에서 같은 이벤트 ID로 재시도하지만, 종료 중이거나 대기열이 가득 찬 경우까지 보장하지 않는다. 운영 검증에서 이 손실 가능성을 확인하고 필요하면 내구성 있는 수신 계층을 추가한다.
- 운영 Discord 앱에서 봇 설치, 사용자 OAuth 연결, 실제 Reaction 수신, 메시지 저장과 웹·Android 보관함 표시를 검증했다. 검증 중 발견한 사용자 토큰 scope 호환성 문제를 [PR #32](https://github.com/pickip-lab/pickip-backend/pull/32)에서 수정했다. 실제 다중 사용자 및 Gateway 장애 복구 검증은 남아 있다.
- 봇 설치를 포함한 OAuth 흐름에는 Discord 서버 관리 권한이 필요하다. 일반 멤버의 계정 연결은 [ADR-006](ADR-006-discord-installation-and-member-connection.md)에서 별도 흐름으로 설계한다.

## Sources

- [Discord OAuth2 및 고급 Bot Authorization](https://docs.discord.com/developers/topics/oauth2)
- [Discord Gateway 이벤트](https://docs.discord.com/developers/events/gateway-events)
- [Discord Gateway Intents](https://docs.discord.com/developers/events/gateway)
- [Discord 사용자 API](https://docs.discord.com/developers/resources/user)
