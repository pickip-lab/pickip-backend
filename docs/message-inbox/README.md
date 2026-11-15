# 수집 메시지 관리 API

PICKIP Access Token이 필요합니다. 목록과 상세 모두 로그인한 사용자가 소유한 메시지만 반환합니다. 연결을 해제한 뒤에도 이미 저장된 메시지는 조회할 수 있습니다.

## 목록

`GET /api/v1/messages`

| Query | 설명 |
|---|---|
| `category` | 생략하면 전체. `DECISION`, `IDEA`, `ISSUE`, `BOOKMARK` 중 하나 |
| `provider` | 생략하면 전체. `SLACK`, `DISCORD`, `MATTERMOST` 중 하나 |
| `size` | 기본 20개, 최소 1개, 최대 100개 |
| `cursor` | 이전 응답의 `nextCursor`. 첫 페이지에서는 생략 |

최신 수집순으로 정렬하며, 수집 시각이 같으면 메시지 ID가 큰 순서입니다. `nextCursor`가 `null`이면 마지막 페이지입니다. 다음 페이지 요청에서는 같은 사용자와 `category`·`provider` 필터를 사용해야 합니다. 다른 사용자나 필터로 커서를 재사용하면 `400 INVALID_MESSAGE_CURSOR`를 반환합니다. 필터 값은 대소문자를 구분하지 않습니다. 이전 형식의 커서는 받지 않으므로 기존 목록을 보던 앱은 첫 페이지부터 다시 요청해야 합니다.

```http
GET /api/v1/messages?category=DECISION&provider=SLACK&size=20
Authorization: Bearer <PICKIP_ACCESS_TOKEN>
```

```json
{
  "items": [
    {
      "id": 42,
      "connectionId": 3,
      "provider": "SLACK",
      "workspaceId": "T123",
      "workspaceName": "My Team",
      "channelId": "C123",
      "channelName": "backend",
      "messageId": "1234567890.123456",
      "messageTs": "1234567890.123456",
      "messageText": "다음 배포부터 Redis를 적용하기로 하죠.",
      "authorId": "U123",
      "authorName": "김개발",
      "permalink": "https://example.slack.com/archives/C123/p1234567890123456",
      "messageCreatedAt": "2009-02-13T23:31:30.123456Z",
      "capturedAt": "2026-11-07T10:00:00Z",
      "categoriesCustomized": false,
      "categories": [
        {"category": "DECISION", "triggerEmoji": "white_check_mark"}
      ],
      "captureTriggers": [
        {"category": "DECISION", "triggerEmoji": "white_check_mark"}
      ]
    }
  ],
  "nextCursor": null
}
```

`messageId`는 플랫폼의 원본 메시지 식별자입니다. `messageTs`는 기존 클라이언트와의 호환을 위해 같은 값을 반환하는 이전 필드이며, 새 앱에서는 `messageId`를 사용합니다. `workspaceName`은 수집 시점의 연결 이름을 저장합니다. 이전에 수집한 기록은 연결 정보와 일치할 때 마이그레이션에서 채우며, 연결 정보가 없으면 `null`일 수 있습니다. `channelName`, `authorName`, `permalink`도 플랫폼에서 값을 얻지 못하면 `null`입니다.

## 상세

`GET /api/v1/messages/{messageId}`

목록 항목과 동일한 필드를 반환합니다. 메시지가 없거나 다른 사용자의 메시지라면 `404 MESSAGE_NOT_FOUND`입니다. `permalink`가 있을 때 앱에서 원본 메시지로 이동할 수 있습니다. GET 요청은 원본 플랫폼 메시지를 새로 조회하지 않고 저장된 스냅샷을 반환합니다.

## 카테고리 변경

`PUT /api/v1/messages/{messageId}/categories`

```json
{"categories": ["DECISION", "BOOKMARK"]}
```

카테고리 목록 전체를 교체합니다. 빈 배열을 보내면 분류 없이 전체 목록에만 남습니다. 중복 값과 잘못된 카테고리는 받지 않습니다. 변경 후 응답은 메시지 상세와 같습니다.

`categories`는 현재 보관함에 적용되는 분류입니다. 직접 변경한 분류의 `triggerEmoji`는 `null`이고 `categoriesCustomized`는 `true`입니다. `captureTriggers`에는 수집을 일으킨 원래 Emoji와 당시 카테고리가 남습니다. 이후 같은 메시지에 새 Reaction이 추가되어도 직접 고른 분류는 자동으로 바뀌지 않습니다.

`DELETE /api/v1/messages/{messageId}/categories`는 직접 고른 분류를 해제하고 Reaction에 따라 저장된 분류로 돌아갑니다. 이 요청은 메시지 자체를 삭제하지 않으며, 변경 후 상세 응답을 반환합니다.

## 메시지 삭제

`DELETE /api/v1/messages/{messageId}`는 `204 No Content`를 반환합니다. 메시지 본문, 카테고리, 작성자 등 PICKIP에 저장된 내용을 삭제합니다. Slack 원본 메시지에는 영향을 주지 않습니다. 같은 원본 메시지에 대해 대기 중이거나 이후 도착하는 Reaction 이벤트가 삭제한 내용을 다시 저장하지 않도록, 사용자 ID와 원본 메시지 식별 정보만 별도로 남깁니다. 삭제한 메시지를 다시 수집하는 기능은 현재 제공하지 않습니다.

다른 사용자의 메시지이거나 이미 삭제된 메시지는 `404 MESSAGE_NOT_FOUND`입니다. 연결 해제 뒤에도 기존에 수집한 메시지는 삭제하거나 분류를 바꿀 수 있습니다.

## 오류

잘못된 `category`, `provider`, `cursor`, `size`는 각각 `400 INVALID_CATEGORY`, `INVALID_PROVIDER`, `INVALID_MESSAGE_CURSOR`, `INVALID_PAGE_SIZE`를 반환합니다. 인증되지 않은 요청은 `401`, 비활성 계정은 `403 USER_NOT_ACTIVE`입니다.

분류 변경 요청의 중복 카테고리는 `400 INVALID_CATEGORIES`입니다. 본문 형식 오류는 `400 INVALID_REQUEST`입니다.

요청 예시는 [`http/messages.http`](../../http/messages.http)에 있습니다.
