# 수집 메시지 조회 API

PICKIP Access Token이 필요합니다. 목록과 상세 모두 로그인한 사용자가 소유한 메시지만 반환합니다. 연결을 해제한 뒤에도 이미 저장된 메시지는 조회할 수 있습니다.

## 목록

`GET /api/v1/messages`

| Query | 설명 |
|---|---|
| `category` | 생략하면 전체. `DECISION`, `IDEA`, `ISSUE`, `BOOKMARK` 중 하나 |
| `provider` | 생략하면 전체. `SLACK`, `DISCORD`, `MATTERMOST` 중 하나 |
| `size` | 기본 20개, 최소 1개, 최대 100개 |
| `cursor` | 이전 응답의 `nextCursor`. 첫 페이지에서는 생략 |

최신 수집순으로 정렬하며, 수집 시각이 같으면 메시지 ID가 큰 순서입니다. `nextCursor`가 `null`이면 마지막 페이지입니다. 다음 페이지 요청에서는 이전과 같은 필터를 사용합니다. 필터 값은 대소문자를 구분하지 않습니다.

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
      "messageTs": "1234567890.123456",
      "messageText": "다음 배포부터 Redis를 적용하기로 하죠.",
      "authorId": "U123",
      "authorName": "김개발",
      "permalink": "https://example.slack.com/archives/C123/p1234567890123456",
      "messageCreatedAt": "2009-02-13T23:31:30.123456Z",
      "capturedAt": "2026-11-07T10:00:00Z",
      "categories": [
        {"category": "DECISION", "triggerEmoji": "white_check_mark"}
      ]
    }
  ],
  "nextCursor": null
}
```

`workspaceName`은 수집 시점의 연결 이름을 저장합니다. 이전에 수집한 기록은 연결 정보와 일치할 때 마이그레이션에서 채우며, 연결 정보가 없으면 `null`일 수 있습니다. `channelName`, `authorName`, `permalink`도 Slack에서 값을 얻지 못하면 `null`입니다.

## 상세

`GET /api/v1/messages/{messageId}`

목록 항목과 동일한 필드를 반환합니다. 메시지가 없거나 다른 사용자의 메시지라면 `404 MESSAGE_NOT_FOUND`입니다. `permalink`가 있을 때 앱에서 원본 메시지로 이동할 수 있습니다. GET 요청은 원본 Slack 메시지를 새로 조회하지 않고 저장된 스냅샷을 반환합니다.

## 오류

잘못된 `category`, `provider`, `cursor`, `size`는 각각 `400 INVALID_CATEGORY`, `INVALID_PROVIDER`, `INVALID_MESSAGE_CURSOR`, `INVALID_PAGE_SIZE`를 반환합니다. 인증되지 않은 요청은 `401`, 비활성 계정은 `403 USER_NOT_ACTIVE`입니다.

요청 예시는 [`http/messages.http`](../../http/messages.http)에 있습니다.
