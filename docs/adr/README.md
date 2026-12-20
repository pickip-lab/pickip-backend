# Architecture Decision Records

PICKIP의 주요 아키텍처 결정을 기록합니다.

| ID | 제목 | 상태 |
|---|---|---|
| [ADR-001](ADR-001-social-oauth-provider-strategy.md) | 소셜 로그인 제공자별 차이를 인증 핵심 로직에서 격리한다 | Accepted |
| [ADR-002](ADR-002-workspace-installation-and-user-connection.md) | Workspace 설치와 사용자별 수집 권한을 분리한다 | Proposed |
| [ADR-003](ADR-003-discord-gateway-and-guild-authorization.md) | Discord Reaction은 Gateway로 받고 Guild 연결은 사용자 승인과 봇 접근을 함께 확인한다 | Proposed |
| [ADR-004](ADR-004-mattermost-server-identity-and-bot-credential.md) | Mattermost 서버 연결에는 사용자 OAuth와 별도 봇 자격 증명을 사용한다 | Proposed |
| [ADR-005](ADR-005-mattermost-websocket-event-identity-and-delivery.md) | Mattermost Reaction은 내용 기반 이벤트 ID로 중복 제거한다 | Proposed |
| [ADR-006](ADR-006-mobile-rendering-and-update-strategy.md) | 모바일 렌더링은 React Native로 유지하고 호환 가능한 변경은 OTA로 배포한다 | Proposed |

새로운 결정이 기존 결정을 대체하면 기존 문서를 수정해 없애지 않고, 새로운 ADR을 추가한 뒤 기존 ADR의 상태를 `Superseded`로 변경합니다.
