# ADR-004: Mattermost 서버 연결에는 사용자 OAuth와 별도 봇 자격 증명을 사용한다

## Status

Proposed

## Date

2026-11-15

## Context

Mattermost는 자체 호스팅할 수 있으며 OAuth 애플리케이션을 **각 서버에 등록**한다. Slack과 Discord처럼 하나의 플랫폼 전체에 통용되는 Client ID가 없다. PICKIP이 임의의 서버 URL을 사용자에게 받아 OAuth를 시작하면 서버별 Client ID·Secret 관리와 URL 검증, 내부 주소 요청 위험까지 동시에 해결해야 한다.

현재 PICKIP 데이터 모델은 Workspace 설치에 공통 봇 자격 증명을 저장하고, 연결에는 사용자별 외부 ID를 기록한다. Mattermost의 사용자 OAuth 토큰을 설치 자격 증명으로 저장하면 두 번째 사용자의 승인 때 첫 번째 사용자의 토큰을 덮어쓰게 된다. 또한 사용자 토큰을 수집에 계속 쓰려면 만료와 갱신, 사용자별 토큰 보관을 새로 설계해야 한다.

## Decision

- 첫 구현은 실행 환경에 등록된 Mattermost 서버 하나만 지원한다. 서버 URL을 Workspace 식별자로 사용하고 OAuth 앱의 Client ID·Secret을 서버 설정으로 둔다. 실제 서버 주소는 HTTPS를 요구한다.
- 사용자 OAuth 코드는 일회용 `state`로 검증한 뒤 사용자 ID 확인에만 사용한다. 사용자 Access Token과 Refresh Token은 저장하지 않는다.
- 운영자가 준비한 봇 계정의 Personal Access Token을 별도로 검증한다. 같은 서버의 설치 자격 증명으로 암호화해 저장하고, 사용자별 연결은 기존 `PlatformConnection` 모델을 사용한다.
- 봇은 수집할 채널의 접근 권한을 운영자가 부여한다. 연결 자체는 봇 토큰의 유효성과 봇 계정 여부만 검증하며, 모든 채널의 접근을 보증하지 않는다.

## Alternatives

1. **사용자 OAuth 토큰을 설치에 저장:** 사용자 간 토큰 덮어쓰기와 권한 혼합이 발생하므로 채택하지 않는다.
2. **사용자별 OAuth 토큰을 새로 저장:** 서버별 OAuth 설정뿐 아니라 갱신과 연결 오류 처리를 새로 설계해야 한다. 필요할 때 별도 모델로 도입한다.
3. **사용자가 임의의 Mattermost 서버 URL을 입력:** 서버별 앱 등록·자격 증명 관리와 안전한 URL 요청 정책이 선행되어야 한다. 현재 범위에서는 한 서버를 배포 설정으로 고정한다.

## Consequences

- Slack·Discord와 같은 설치·사용자 연결 구조를 재사용한다.
- 한 PICKIP 배포가 여러 Mattermost 서버를 동시에 연결하지는 못한다. 확장할 때 서버별 OAuth 설정 저장과 서버 URL 검증을 설계해야 한다.
- 봇 토큰이 폐기되거나 봇이 채널에서 빠지면 Reaction 수신 또는 메시지 조회가 실패할 수 있다. 실제 서버의 봇 권한 검증은 후속 수집 기능과 운영 검증에서 다룬다.
- 실제 Mattermost 서버의 OAuth 응답과 권한 동작은 아직 확인하지 못해 상태를 Proposed로 둔다.

## Sources

- [Mattermost OAuth 2.0 앱 등록](https://docs.mattermost.com/developers/integrate/apps/authentication/oauth2)
- [Mattermost Personal Access Token](https://docs.mattermost.com/developers/integrate/reference/personal-access-token)
