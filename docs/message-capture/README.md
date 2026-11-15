# 메시지 수집

수집 작업은 [플랫폼 공통 이벤트 수신함](../reaction-events/README.md)에서 처리할 이벤트를 가져와 플랫폼별 메시지 조회 구현체에 전달합니다.

## Slack

규칙에 맞아 `PENDING` 상태로 저장된 `reaction_added` 이벤트를 백그라운드에서 처리합니다. 봇 토큰으로 Slack의 [`reactions.get`](https://docs.slack.dev/reference/methods/reactions.get/)을 호출하여 Reaction 대상 메시지의 본문, 작성자 ID, 작성 시각, permalink를 조회합니다. [`conversations.info`](https://docs.slack.dev/reference/methods/conversations.info/)와 [`users.info`](https://docs.slack.dev/reference/methods/users.info/)로 채널명과 작성자명을 채웁니다. 두 이름의 조회가 실패하면 이름 없이 메시지를 저장합니다.

## Slack 앱 권한

봇에 `reactions:read`, `channels:history`, `groups:history`, `channels:read`, `groups:read`, `users:read` scope를 설정합니다. 추가한 scope는 기존 설치에 자동 반영되지 않으므로 앱을 Workspace에 재설치하고 PICKIP 연결을 다시 진행해야 합니다. 봇이 접근할 수 있는 채널의 메시지만 조회할 수 있습니다.

## 저장 방식

- 메시지는 사용자, 플랫폼, Workspace, 채널, 메시지 시각의 조합으로 한 번 저장합니다. 같은 메시지에 다른 Reaction이 추가되면 기존 메시지에 카테고리와 Emoji 기록을 추가합니다.
- 첫 수집 시의 본문과 메타데이터를 스냅샷으로 보관합니다. 이후 Slack 원본 편집은 저장된 본문을 변경하지 않습니다.
- PICKIP에서 메시지를 삭제하면 원본 식별 정보만 남겨 해당 메시지가 다시 자동 수집되지 않도록 합니다. Slack 원본은 삭제하지 않습니다.
- 수집 시점에 사용자 연결, Workspace 설치, 사용자 상태를 다시 확인합니다. 비활성 상태가 되었다면 이벤트를 `IGNORED`로 전환합니다.
- 숫자 ID를 사용하며 테이블 사이에는 물리적인 Foreign Key를 두지 않습니다.

## 재시도와 상태

수집 작업은 기본 5초 간격으로 대기 이벤트를 확인합니다. 한 작업자가 이벤트를 점유하는 시간은 60초입니다. 작업자가 중단되면 점유 시간이 지난 이벤트를 다른 작업자가 다시 처리할 수 있습니다. 일시적 Slack 오류와 저장 오류는 5초부터 최대 1시간까지 지수적으로 재시도하며, 10회 시도 후 `FAILED`로 종료합니다. 접근 권한 부족이나 삭제된 메시지처럼 영구적인 오류는 즉시 `FAILED`로 기록합니다. 실패 기록에는 토큰이나 메시지 본문을 남기지 않습니다.

bot token 무효·폐기 또는 필수 scope 부족이 확인되면 같은 Workspace 설치와 사용자 연결을 `ERROR`로 표시하고 이벤트를 `WAITING_CONNECTION`에 둡니다. OAuth 재연결이 완료되면 대기 이벤트가 다시 `PENDING`으로 이동합니다. 다른 사용자의 연결 해제는 복구 대상을 줄일 뿐, 남아 있는 사용자 연결을 자동으로 해제하지 않습니다. 자세한 복구 절차는 [Slack 플랫폼 연결](../platform-connection/README.md)을 참고하세요.

`pickip.capture.enabled=false`로 작업을 끌 수 있고 `pickip.capture.poll-interval`로 확인 간격을 조절할 수 있습니다. 테스트 프로필에서는 작업을 자동 실행하지 않습니다.

저장한 메시지는 [수집 메시지 API](../message-inbox/README.md)에서 조회할 수 있습니다. 실제 Slack Workspace 검증은 앱 권한과 서로 다른 사용자의 연결 환경이 준비되면 진행해야 합니다.

## Mattermost

Mattermost 게시글 조회에는 봇 토큰으로 `/api/v4/posts/{postId}`, `/api/v4/channels/{channelId}`, `/api/v4/users/{userId}`, `/api/v4/teams/{teamId}`를 사용합니다. 공개·비공개 채널의 게시글만 저장하고 DM은 제외합니다. 게시글 조회에 실패하면 공통 재시도·실패 상태 처리에 따라 이벤트를 기록합니다. 연결 설정과 이벤트 수신 방식은 [Mattermost 서버 연결](../mattermost-connection/README.md)을 참고합니다.
