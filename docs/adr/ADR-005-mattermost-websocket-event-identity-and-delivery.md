# ADR-005: Mattermost Reaction은 내용 기반 이벤트 ID로 중복 제거한다

- 상태: Proposed
- 날짜: 2026-11-15

## 배경

Mattermost WebSocket의 `reaction_added`는 게시글 ID, Reaction 사용자 ID, 이모지 이름과 Reaction 생성 시각을 제공한다. WebSocket 연결의 순서 번호는 연결이 바뀌면 다시 시작할 수 있어, 순서 번호만 외부 이벤트 ID로 쓰면 재연결이나 복수 PICKIP 인스턴스에서 같은 Reaction을 다른 이벤트로 볼 수 있다. 반면 현재 `reaction_events`는 `provider`와 `external_event_id`를 유일하게 관리한다.

## 결정

1. 서버 URL, 사용자 ID, 게시글 ID, 이모지 이름, Reaction 생성 시각을 구분자로 연결하고 SHA-256 해시를 계산한다. `reaction:` 접두어를 붙여 Mattermost의 `external_event_id`로 사용한다.
2. `reaction_added`만 수신하며, 이모지 이름은 서버가 전달한 소문자 이름으로 검증한다. 게시글의 채널 ID는 Reaction 본문 또는 이벤트의 broadcast에서 가져온다.
3. WebSocket 연결은 끊기면 지수 간격으로 재연결하고 ping/pong으로 정지한 연결을 감지한다. DB가 일시적으로 실패하면 크기가 제한된 메모리 대기열에서 재시도한다.
4. 게시글 수집 시 채널 종류를 다시 확인해 공개·비공개 채널만 저장한다. 수신 이벤트의 정보만 믿고 메시지를 저장하지 않는다.

## 고려한 대안

- **WebSocket 순서 번호:** 구현은 단순하지만 재연결 후 식별자가 안정적이지 않다.
- **사용자·게시글·이모지 조합:** 같은 사람이 Reaction을 지웠다가 다시 추가하는 경우까지 하나의 이벤트로 합쳐 버린다.
- **원시 필드를 그대로 연결:** 길이 제한과 서버 URL·이모지 이름의 길이를 함께 관리해야 한다.

## 결과와 한계

같은 Reaction이 재전달되더라도 공통 수신함에서 한 번 분류한다. 제거 후 다시 추가하면 생성 시각이 달라 새 이벤트로 처리한다. 다만 WebSocket은 재생 가능한 내구성 있는 이벤트 로그가 아니다. PICKIP이 중단되거나 대기열이 가득 찬 동안의 Reaction은 자동 복구되지 않는다. 실제 Mattermost 서버와 봇 권한을 사용한 검증 전까지 상태를 Proposed로 둔다.

## 참고

- [Mattermost WebSocket API](https://docs.mattermost.com/api/reference/mattermost-api)
- [Mattermost Reaction 이벤트 구현](https://github.com/mattermost/mattermost/blob/master/server/channels/app/reaction.go)
