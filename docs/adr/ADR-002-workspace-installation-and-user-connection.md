# ADR-002: Workspace 설치와 사용자별 수집 권한을 분리한다

## Status

Proposed

## Date

2026-11-07

## Context

PICKIP은 사용자가 직접 Reaction을 남긴 메시지만 그 사용자에게 수집한다. 같은 Slack Workspace를 여러 PICKIP 사용자가 연결할 수 있지만, 한 사용자가 연결을 해제해도 다른 사용자의 연결과 이미 수집된 메시지는 유지되어야 한다.

Slack OAuth 설치 응답에는 Workspace의 `team.id`, 설치를 승인한 사람의 `authed_user.id`, Workspace에서 API를 호출하는 데 쓰는 bot token이 함께 온다. `reaction_added` 이벤트의 `team_id`는 Workspace를, `event.user`는 Reaction을 누른 사람을 나타낸다. 이벤트의 `authorizations.user_id`는 이벤트를 볼 수 있는 승인 주체 중 하나이며 Reaction을 누른 사람과 같다고 보장할 수 없다. 이벤트가 여러 사용자에게 보이더라도 Slack은 한 이벤트를 전달할 수 있다.

PR #4의 초기 V2 모델은 `PlatformConnection` 한 행에 PICKIP `user_id`, Slack Workspace ID, Slack 사용자 ID, 암호화한 bot token을 함께 저장했다. 키는 `(user_id, provider, external_workspace_id)`로 유일했지만, **같은 Slack 사용자 ID가 두 PICKIP 계정에 연결되는 경우**와 **Workspace 설치의 자격 증명을 여러 사용자 행에 복제하는 경우**를 별도로 해결하지 못했다. V3 마이그레이션과 서비스 변경으로 분리 모델을 구현했으며, 실제 Slack 다중 사용자 동작을 확인하기 전이므로 결정 상태는 `Proposed`로 유지한다.

Reaction Rule과 Webhook 처리를 구현하기 전에 설치의 수명 주기, 사용자의 수집 권한, 이벤트 소유자 결정 기준을 정해야 한다.

## Decision Drivers

- 동일 Workspace의 여러 PICKIP 사용자가 서로의 연결과 수집 메시지에 영향을 주지 않아야 한다.
- 한 Slack Reaction은 실제로 누른 사용자 한 명의 PICKIP 계정에만 귀속되어야 한다.
- Workspace 자격 증명 변경과 사용자 연결 해제를 독립적으로 처리해야 한다.
- 외부 플랫폼의 설치·토큰 모델이 사용자별 연결 도메인에 그대로 강제되지 않아야 한다.
- Slack Connect 또는 Enterprise 설치를 아직 지원하지 않는 MVP의 범위를 명시해야 한다.
- 테이블 간 물리적 Foreign Key를 만들지 않는 기존 DB 규칙을 유지해야 한다.

## Alternatives Considered

### 1. 현재처럼 사용자별 연결 행마다 bot token 저장

각 `PlatformConnection`이 사용자 소유권, Slack 사용자 ID, Workspace ID, 암호화한 bot token을 모두 가진다.

장점:

- 테이블과 조회 경로가 단순하다.
- 초기 V2 모델만 유지한다면 Rule과 Webhook을 기존 테이블에 이어 붙일 수 있다.
- 사용자 연결 해제 시 해당 행의 자격 증명을 바로 지울 수 있다.

단점:

- Workspace 단위 자격 증명이 사용자 수만큼 복제된다.
- 토큰이 갱신되거나 무효화되면 같은 Workspace의 여러 행을 일관되게 갱신해야 한다.
- 한 Slack 사용자가 두 PICKIP 계정에 연결되면 `event.user`만으로 수집 대상이 하나로 결정되지 않는다.
- 마지막 사용자 연결 해제와 Slack 앱 설치 해제의 의미가 구분되지 않는다.

### 2. Workspace 설치와 사용자별 연결을 분리

`PlatformInstallation`은 `(provider, external_workspace_id)`별 설치 상태와 암호화한 bot token을 관리한다. `PlatformConnection`은 PICKIP `user_id`, Slack `external_user_id`, 설치 ID, 사용자별 연결 상태를 관리한다.

장점:

- bot token을 Workspace 설치당 한곳에서 관리한다.
- 사용자 연결 해제가 다른 사용자의 연결을 폐기하지 않는다.
- 이벤트의 Workspace와 Reaction 주체를 각각 설치와 사용자 연결에 대응시킬 수 있다.
- 이후 플랫폼의 자격 증명 유형이 달라져도 설치와 사용자 권한의 책임을 구분할 수 있다.

단점:

- 테이블, 서비스, 트랜잭션과 상태 전이가 추가된다.
- 마지막 연결 해제 후 남은 Slack 설치와 자격 증명의 처리 정책이 필요하다.
- 기존 `platform_connections`의 자격 증명을 설치 테이블로 옮기는 마이그레이션이 필요하다.

### 3. Workspace 설치 하나를 한 PICKIP 사용자가 소유

Workspace당 연결을 하나만 허용하고 최초 연결 사용자가 설치와 수집을 소유한다.

장점:

- 자격 증명과 소유자가 하나로 결정된다.
- 저장 모델이 단순하다.

단점:

- 같은 Workspace의 동료가 각자 Reaction을 수집한다는 제품 요구사항을 충족하지 못한다.
- 설치한 사용자와 실제 Reaction을 누른 사용자를 혼동한다.

## Proposed Decision

**2번을 채택하고, Workspace 설치와 사용자별 연결을 별도 수명 주기로 관리할 것을 제안한다.** PR #4 브랜치에 구현과 자동 테스트를 추가했지만, 실제 Slack Workspace에서 확인하기 전까지 최종 채택으로 간주하지 않는다.

### 설치와 연결의 경계

- `PlatformInstallation`: 플랫폼·Workspace별 설치 상태, 암호화한 API 자격 증명, 자격 증명 갱신 및 오류 상태를 소유한다. 현재 Slack MVP에서는 Workspace 단위 bot token을 저장한다.
- `PlatformConnection`: PICKIP 사용자와 플랫폼 사용자의 연결, 사용자의 수집 활성 상태를 소유한다. 암호화한 bot token은 소유하지 않는다. 기존 API와 이벤트 조회를 위해 provider·Workspace ID·이름 스냅샷은 유지한다.
- 두 테이블의 연관은 숫자 식별자의 논리 참조로 표현하며 물리적인 FK는 두지 않는다. 서비스 트랜잭션에서 설치 존재 여부와 접근 권한을 검증한다.
- 같은 PICKIP 사용자는 같은 Workspace에 활성 연결을 하나만 가질 수 있다. 동일 `(provider, external_workspace_id, external_user_id)` 역시 동시에 둘 이상의 활성 PICKIP 계정에 귀속되지 않도록 제약한다. 다른 PICKIP 계정으로 이전하는 흐름은 기존 연결 해제 후 재연결로 정의한다.

### 이벤트의 소유자 결정

Slack `reaction_added`가 오면 서명을 검증한 뒤 `team_id`로 설치를 찾고, **`event.user`**와 Workspace ID로 활성 사용자 연결을 찾는다. `authorizations.user_id`나 메시지 작성자 `item_user`를 수집 소유자로 쓰지 않는다. 연결이 없거나 비활성 상태이면 수집하지 않는다. Rule은 찾아낸 사용자 연결을 기준으로 조회한다.

하나의 Slack 이벤트가 재전송되더라도 중복 수집되지 않도록 이벤트 ID 기반 멱등성은 Webhook/수집 PR에서 별도로 처리한다. 이 ADR은 그 저장 구조까지 결정하지 않는다.

### 연결 해제와 설치 해제

사용자의 연결 해제는 해당 사용자의 수집만 중단한다. bot token을 Slack에서 즉시 폐기하거나 Workspace 앱을 제거하지 않는다. 다른 활성 연결이 있으면 설치와 자격 증명을 유지한다. 마지막 활성 연결이 해제되면 로컬 자격 증명은 제거하고 설치를 비활성화한다. Slack 쪽 앱 설치가 남아 이벤트가 도착해도 활성 연결이 없으므로 무시한다. 다시 연결하려면 OAuth 설치 흐름을 거친다.

Slack 측 권한 제거·앱 제거·토큰 오류로 설치가 사용할 수 없게 되면 설치를 `ERROR`로 전환하고 해당 설치에 매달린 연결로 새 메시지를 수집하지 않는다. 개별 사용자 연결 상태와 설치 오류를 구분하여 노출하는 API 응답 정책은 구현 시 정한다.

## Consequences

### Positive

- Workspace 공유 자격 증명과 사용자별 수집 권한이 각각 한 곳에서 관리된다.
- 다른 사용자의 연결 해제 때문에 나의 수집이 중단되는 일을 막을 수 있다.
- 이벤트 귀속이 `(provider, workspace, reaction actor)`로 명확해진다.
- 동일 Slack 사용자의 중복 PICKIP 계정 연결로 생기는 모호함을 제약할 수 있다.

### Negative

- PR #4의 단일 테이블 모델에서 분리 모델로 옮기는 마이그레이션과 서비스 변경이 필요하다.
- 설치가 존재하지만 활성 사용자 연결이 없는 상태를 관리해야 한다.
- Workspace bot token의 접근 범위는 사용자별 수집 권한보다 넓을 수 있으므로, 이벤트 필터와 서비스 접근 제어가 정확해야 한다.
- 사용자가 권한을 제거한 사실을 Webhook보다 늦게 알 수 있어 토큰 오류 감지와 상태 전이가 필요하다.

## Validation

자동 테스트로 확인한 항목:

- PostgreSQL V2→V3 마이그레이션과 BIGINT IDENTITY·물리적 FK 미사용 규칙
- 서로 다른 Slack 사용자 두 명이 같은 Workspace에 연결될 때 설치 행 하나만 유지
- 첫 사용자 연결 해제 후 설치 자격 증명 유지, 마지막 사용자 연결 해제 후 로컬 자격 증명 제거
- 동일 Slack 사용자 ID를 두 PICKIP 계정에 활성 연결하려는 요청 차단

실제 Slack Workspace에서 확인해야 할 항목:

- 실제 Slack Workspace에서 두 사용자의 OAuth 재설치가 bot token에 미치는 영향을 확인한다.
- bot scope만 요청한 `oauth.v2.access` 응답에서 `authed_user.id`를 안정적으로 받는지 확인한다.
- 동일 Workspace의 두 PICKIP 사용자가 각자 Reaction했을 때 이벤트 `team_id`, `event.user`, `authorizations` 값을 확인한다.
- 앱 설치 제거 또는 bot token 폐기 후 이벤트·API 오류가 설치 상태로 반영되는지 확인한다.

## Follow-up Actions

- 실제 Slack 검증 결과를 확인한 뒤 ADR 상태를 `Accepted` 또는 `Rejected`로 변경한다.
- V3 데이터 마이그레이션은 같은 Workspace의 활성 연결 중 최근 token을 설치 자격 증명으로 선택한다. 이미 저장된 토큰의 불일치나 동일 Slack 사용자 중복 활성 연결이 있는 환경에서는 배포 전에 데이터를 점검한다.
- `PlatformInstallation`의 유일성 범위에 Slack App ID가 필요한지 운영 환경 구성을 기준으로 결정한다.
- Slack Connect와 Enterprise 조직 전체 설치를 지원할 때 Workspace 식별과 설치 단위를 재검토한다.

## Related Documents

- [Slack 플랫폼 연결 설정 및 API](../platform-connection/README.md)
- [`PlatformConnection`](../../src/main/java/com/pickip/platform/domain/PlatformConnection.java)
- [`PlatformConnectionService`](../../src/main/java/com/pickip/platform/service/PlatformConnectionService.java)
- [Slack OAuth 설치 문서](https://docs.slack.dev/authentication/installing-with-oauth/)
- [Slack Events API 문서](https://docs.slack.dev/apis/events-api/)
- [Slack `reaction_added` 이벤트 문서](https://docs.slack.dev/reference/events/reaction_added/)
- [Slack `auth.revoke` 문서](https://docs.slack.dev/reference/methods/auth.revoke)
