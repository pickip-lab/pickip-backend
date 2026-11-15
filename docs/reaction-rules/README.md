# Reaction Rule

PICKIP 사용자는 자신의 플랫폼 연결마다 어떤 Reaction을 어느 카테고리로 수집할지 설정합니다. 카테고리는 `DECISION`, `IDEA`, `ISSUE`, `BOOKMARK` 네 가지입니다. 기본 규칙은 자동 생성하지 않습니다.

## 이모지 이름

Slack 연결에는 `reaction_added` 이벤트의 `reaction` 필드와 **정확히 같은 이름**을 입력합니다. 예를 들어 `thumbsup`, `white_check_mark`, `bulb`를 사용합니다. `✅` 같은 화면용 Unicode 문자나 `:thumbsup:`처럼 양쪽에 콜론을 붙인 표기는 받지 않습니다. 피부색 변형은 `thumbsup::skin-tone-2` 형식을 사용할 수 있습니다. Slack 사용자 정의 이모지도 이벤트에서 전달되는 이름으로 등록합니다.

이모지의 원시 식별자는 플랫폼마다 다르므로 플랫폼별 처리기로 검증합니다. Discord에서는 Unicode 이모지 문자 또는 `custom:<이모지 ID>`를 사용합니다. Mattermost에서는 `reaction_added`의 `emoji_name` 값을 그대로 사용하며, `white_check_mark`처럼 소문자 이름을 콜론 없이 입력합니다. `✅` 같은 Unicode 문자는 Mattermost 규칙에서 받지 않습니다.

## API

모든 요청에는 PICKIP Bearer Access Token이 필요합니다. `{connectionId}`는 내 플랫폼 연결 ID입니다. 다른 사용자의 연결 ID 또는 그 안의 Rule ID는 조회·변경할 수 없습니다.

| Method | Endpoint | 설명 |
|---|---|---|
| `GET` | `/api/v1/platform-connections/{connectionId}/reaction-rules` | 규칙 목록 |
| `POST` | `/api/v1/platform-connections/{connectionId}/reaction-rules` | 규칙 등록 (`201`) |
| `PUT` | `/api/v1/platform-connections/{connectionId}/reaction-rules/{ruleId}` | 이모지·카테고리 전체 변경 |
| `DELETE` | `/api/v1/platform-connections/{connectionId}/reaction-rules/{ruleId}` | 규칙 삭제 (`204`) |

등록 및 변경 요청 본문:

```json
{"emoji":"white_check_mark","category":"DECISION"}
```

같은 연결에서 동일 이모지의 규칙은 하나만 허용합니다. 중복 등록 또는 중복되게 수정하면 `409 DUPLICATE_REACTION_RULE`을 반환합니다. 다른 연결에는 같은 이모지를 별도로 등록할 수 있습니다. 연결이 해제되어도 규칙은 유지되며, 사용자가 자신의 해제된 연결의 규칙을 조회·수정할 수 있습니다.

규칙 변경은 **이후 수신되는 Reaction**부터 적용합니다. 이미 수집된 메시지의 카테고리는 소급 변경하지 않습니다. 등록되지 않은 Reaction은 무시합니다.

[`http/reaction-rules.http`](../../http/reaction-rules.http)에서 요청 예시를 사용할 수 있습니다. Slack Reaction 이름은 [Slack 이벤트 문서](https://docs.slack.dev/reference/events/reaction_added/)의 `reaction` 필드를 참고합니다.
