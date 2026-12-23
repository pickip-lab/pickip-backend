# ADR-006: Discord 서버 설치와 일반 멤버 연결을 분리한다

## Status

Accepted (2026-12-24)

## Context

Discord 봇을 Guild에 설치할 때는 서버 관리 권한이 필요하다. PICKIP의 초기 연결은 설치와 사용자 인증을 한 번에 처리하므로 이미 봇이 설치된 서버의 일반 멤버도 관리 권한을 요구받았다. PICKIP의 `PlatformInstallation`과 `PlatformConnection`은 공유 봇 자격 증명과 사용자별 Reaction Rule을 분리하고 있어 두 승인 흐름을 분리할 수 있다.

## Decision

- 관리자는 기존 `bot identify guilds.members.read` OAuth로 봇 설치와 계정 연결을 완료한다. 일반 멤버는 `identify guilds` OAuth로 자신의 계정과 소속 Guild만 확인한다.
- 선택 목록은 OAuth 응답으로 확인한 사용자 Guild와 PICKIP 설치 기록의 교집합으로 제한한다. 최종 선택에서 봇의 Guild 접근 및 대상 사용자의 현재 Guild 멤버십을 Discord API로 재확인한다. 공유 설치가 정상이라면 기존 암호화 자격 증명을 재사용한다.
- OAuth 코드 교환 이후 사용자 토큰을 보관하지 않는다. 최대 200개인 사용자 Guild 목록 중 PICKIP에 설치 기록이 있는 ID와 사용자 ID만 일시적으로 연결 시도에 저장한다. 서버 선택 후 임시 정보를 제거한다.
- 설치 또는 연결 선택과 Guild 선택은 공용 브라우저 화면에서 처리한다. 웹과 기존 Android 앱의 OAuth callback 계약을 유지한다. 각 단계에서 발급한 일회용 티켓의 해시만 저장하며, 이전 티켓은 교체 후 재사용할 수 없다. 서버 선택 시 승인된 Guild인지 검사하고 선택 작업을 선점해 중복 완료를 방지한다.

## Consequences

- 동일 Guild를 여러 PICKIP 사용자에게 연결할 수 있고 Reaction Rule 및 메시지 보관함은 사용자마다 별도로 관리한다.
- 설치 기록이 오래되었거나 봇이 제거된 경우 선택 단계에서 Discord API 확인에 실패할 수 있다. 관리자가 다시 설치할 수 있다.
- 브라우저 화면과 백엔드 API를 함께 배포해야 하므로 공용 화면을 먼저 배포한다. 기존 Android 앱은 OAuth 브라우저를 통해 동일한 화면을 이용한다.
- 운영에서 기존 Discord 계정을 멤버 전용 OAuth로 승인하고 서버 선택 후 기존 설치·연결·규칙이 유지되는 것을 검증했다. 기존 Android 앱에서 공용 화면 진입과 취소 후 복귀도 확인했다. 두 사용자 격리는 통합 테스트로 검증했으며 서버 관리 권한이 없는 별도 실계정 검증은 남아 있다. [운영 검증 기록](../discord-connection/README.md#일반-멤버-연결-검증-2026-12-24)

## Sources

- [Discord OAuth2 scopes](https://docs.discord.com/developers/topics/oauth2)
- [Get Current User Guilds](https://docs.discord.com/developers/resources/user#get-current-user-guilds)
- [Get Guild Member](https://docs.discord.com/developers/resources/guild#get-guild-member)
