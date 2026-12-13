# NTF-01 알림 정책과 ERD

알림 저장소에서 구현에 필요한 내용을 요약한다. 팀 공통 계약은 `dev@42d8fb94`의 문서가 기준이다. [PRD §6.8·§6.10](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/prd.md#68-알림--ntf) · [알림 API](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md) · [공통 API](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/README.md#서비스-id와-gateway-매칭)

## 내 알림함과 읽음 처리

공통 계약에서 알림 API는 Bearer 액세스 토큰으로 로그인한 본인에게 제공한다. Gateway가 `/notification-service/api/**`를 서비스의 `/api/**`로 연결하면, 알림 서비스는 내부 토큰으로 검증한 `Principal`의 UUID를 수신자로 사용한다. 유효한 내부 신원이 없으면 알림 API는 `401 UNAUTHORIZED`를 반환한다. [알림함 이슈 #5](https://github.com/louie-kury/KJM-notification-service/issues/5) · [Gateway 연동 이슈 #7](https://github.com/louie-kury/KJM-notification-service/issues/7)

| 서비스 API | 동작 |
| --- | --- |
| `GET /api/notifications` | 생성 시각과 내부 ID 내림차순으로 내 알림을 반환한다. 페이지는 0부터 시작하고 크기는 기본 10개·최대 50개다. 목록과 총건수는 같은 `REPEATABLE READ` 스냅샷을 사용한다. 빈 페이지는 200과 빈 목록을 반환한다. |
| `GET /api/notifications/unread-count` | 내 알림에서 `read_at IS NULL`인 건수를 센다. 미읽음이 0이면 화면에서 숫자를 숨긴다. |
| `PATCH /api/notifications/{notificationId}/read` | 알림의 외부 UUID로 찾아 읽음 처리한다. 반복 요청에도 최초 읽음 시각을 보존한다. 타인의 ID와 존재하지 않는 ID는 같은 404를 반환한다. |
| `POST /api/notifications/read-all` | `READ COMMITTED` 트랜잭션에서 최초 조회 시점에 보인 본인의 미읽음 ID를 고정한다. 그중 여전히 미읽음인 행을 갱신하고, 갱신 건수·처리 후 다시 센 미읽음 수·완료 시각을 반환한다. 이후 커밋된 알림은 갱신 대상에서 빠져 있으며, 재조회 전에 커밋되면 미읽음 수에 포함된다. |

알림의 DB 시각은 UTC로 해석하며 API는 UTC 오프셋이 포함된 시각을 반환한다.

알림 대상은 선택 값이다. 대상이 삭제되거나 현재 권한으로 접근할 수 없어도 알림은 유지하고 사용자에게 접근 불가를 안내한다. 대상 상세는 조회 시점의 권한으로 검사한다.

## 실시간 구독

Gateway의 `GET /notification-service/api/notifications/stream`에 `Authorization: Bearer <access_token>`과 `Accept: text/event-stream` 헤더를 보낸다. 서비스 경로는 `GET /api/notifications/stream`이다. 계정은 Gateway 내부 신원에서 결정하고 토큰은 헤더로만 전달한다.

연결에 성공하면 `200 text/event-stream`과 `:connected` 주석이 도착한다. 유지 신호는 30초마다 보내는 `:heartbeat` 주석이다. 댓글·대댓글 작성, 팔로우, 게시글·댓글·대댓글 좋아요 알림이 새로 저장되거나 개별·전체 읽음으로 미읽음 행이 변경되면, 커밋 후 해당 계정의 열린 연결마다 다음 이벤트를 보낸다.

```text
event:UNREAD_COUNT_CHANGED
data:{}

```

클라이언트는 이벤트를 받을 때 미읽음 수를 재조회한다. 중복 이벤트, 자기 댓글·자기 대댓글·자기 팔로우·자기 좋아요, 반복 읽음, 변경 없는 모두 읽음, 롤백에서는 이벤트가 발생하지 않는다. 이벤트 이력은 보관하지 않으므로 재접속 직후에는 목록과 미읽음 수를 모두 조회한다.

스트림 응답을 시작하기 전에 인증에 실패하거나 연결 준비 중 내부 토큰이 만료되면 `401 UNAUTHORIZED`를 반환한다. 인스턴스의 연결 한도(기본 64개)에 도달하거나 준비 중 해당 연결의 대기열이 가득 차면 `503 NOTIFICATION_STREAM_UNAVAILABLE`을 반환한다. 응답이 시작된 뒤에는 내부 토큰 만료, 전송 실패, 대기열 포화 시 해당 연결만 종료한다.

단일 알림 인스턴스는 Gateway가 서명한 내부 토큰의 `exp`를 연결 기한으로 사용한다. 외부 액세스 토큰이 먼저 만료되는 경우의 종료 시점은 Gateway와 후속 확인이 필요하다. 갱신된 액세스 토큰으로 새 스트림을 열고 목록과 미읽음 수를 재조회하는 검증은 AUTH-003 배포 후 진행한다. [이슈 #17](https://github.com/louie-kury/KJM-notification-service/issues/17)

## Gateway 내부 신원

- Gateway는 `X-Internal-Token`과 `X-Account-Id`를 각각 하나씩 전달한다. 알림 서비스는 키 길이에 맞는 HMAC 서명, `iss=gateway`, 유일한 `aud=notification-service`를 확인한다. 문자열 `sub`, `accountId`, `X-Account-Id`는 같은 UUID여야 한다.
- `iat`와 `exp`는 명시해야 하며 토큰 수명은 최대 60초다. 만료 시각에 도달한 토큰과 발급 시각이 서비스 시계보다 5초 넘게 앞선 토큰은 거부한다. `nbf`가 있으면 해당 시각 이후에 사용한다.
- Gateway가 실제 서명에 쓰는 키 원문을 `NOTIFICATION_INTERNAL_TOKEN_SECRET`으로 전달한다. `notification.gateway.internal-token-secret`을 명시하면 빈 값도 환경변수보다 우선한다. 공백과 `${…}` 문자열을 포함해 원문 그대로 UTF-8 바이트를 얻는다. 양쪽의 키 바이트가 같아야 하며, 길이에 따라 32~47바이트는 HS256, 48~63바이트는 HS384, 64바이트 이상은 HS512로 검증한다. [개발 Secret 전환과 롤백](../deploy/README.md#개발-내부-토큰-secret-전환)

초기 로컬 통합 검증에서는 Gateway `dev@dcd288c`와 Auth `dev@cbb1ad9`로 로그인 후 알림 라우트 연결을 확인했다. [당시 Gateway 라우트 설정](https://github.com/louie-kury/gateway/blob/dcd288c5f6dd0b3cb9b089ef6ca5cdeaa2f224be/src/main/resources/application.yaml) · [당시 Gateway 내부 토큰 발급](https://github.com/louie-kury/gateway/blob/dcd288c5f6dd0b3cb9b089ef6ca5cdeaa2f224be/src/main/java/com/example/gateway/adapter/out/jwt/HmacInternalTokenIssuer.java)

## 알림 생성·실시간·운영 정책

| 이벤트 | 수신 규칙 |
| --- | --- |
| 댓글 등록 | 게시글 작성자에게 보낸다. 자기 댓글은 제외한다. |
| 대댓글 등록 | 직접 답글을 받은 댓글의 작성자에게 보낸다. 자기 대댓글은 제외한다. |
| 게시글·댓글·대댓글 좋아요 | 좋아요가 달린 대상의 작성자에게 보낸다. 자기 좋아요는 제외한다. |
| 팔로우·재팔로우 | 팔로우를 받은 사용자에게 보낸다. 재팔로우는 새 이벤트로 처리하고 언팔로우는 제외한다. |
| 신고 검토 완료 | 신고자에게 완료 사실만 알린다. |

- 댓글·대댓글·팔로우 알림은 서비스가 주입받은 `Clock`의 현재 시각을 UTC 초 단위로 잘라 각각 `Notification.createComment`, `Notification.createReply`, `Notification.createFollow`에 전달한다. 두 서비스는 `NotificationWritePort.insertIfAbsent`를 통해 같은 수신자와 이벤트 ID에 대해 알림을 한 건만 저장한다.
- 내부 outbox 발행은 7단계 후속 구현 범위다. 직전 실패부터 10초·1분·5분을 기다려 최대 세 번 재시도한다. 마지막 재시도도 실패하면 운영자가 수동 재처리하고, 발행에 성공한 기록은 7일 보관한다.

### 읽은 알림 정리와 중복 방지

정리 작업은 최초 읽은 시각 `read_at`부터 UTC 기준 24시간 이상 지난 알림을 삭제한다. `read_at`이 NULL인 미읽음 알림은 보관한다. 앱 기동 한 시간 뒤 처음 실행하고, 직전 실행이 끝난 뒤 한 시간마다 오래된 순서로 최대 500건씩 삭제한다. 배치마다 커밋하고 정리 완료 건수를 로그에 남긴다. 읽은 알림 정리는 미읽음 수 변경 신호를 보내지 않는다. [이슈 #20](https://github.com/louie-kury/KJM-notification-service/issues/20)

팀 공용 저장소의 변경 SQL은 `notification_event_receipt`를 만들고 기존 알림의 수신자·이벤트 키를 이관한 뒤 `notification`에 `(read_at, id)` 정리 인덱스를 추가한다. 신규 알림과 중복 판정 키는 같은 트랜잭션에서 저장한다. 중복 판정 키는 알림 정리 후에도 보관해 같은 이벤트의 재수신을 차단한다. 중복 판정 테이블은 식별자만 저장하며 별도 만료 정책은 미정이다. [팀 공용 저장소](https://github.com/louie-kury/docker-compose)

이관 중 구버전 앱이 계속 저장하면 해당 알림의 중복 판정 키가 빠질 수 있다. 이관 시작부터 새 버전 전환 완료까지 알림 쓰기 일시 중지 시점을 조율하고, 전환 전에 키 누락이 0건인지 확인한다. 서비스도 기동 중 두 테이블의 구조·키·정리 인덱스와 기존 알림의 중복 판정 키 누락 여부를 읽기 전용으로 확인한다. 필요한 구조나 키가 빠져 있으면 기동을 중단한다. [팀 개발 서버 기동](../README.md#팀-개발-서버-기동)

## 팔로우 알림 생성

[멤버 #35 재합의](https://github.com/louie-kury/KJH-member-service/issues/35#issuecomment-7617736804)에 따라 멤버 서비스가 팔로우 확정 시 양쪽 회원의 유효성을 판단한다. 확정 전 탈퇴 정리가 끝났으면 이벤트를 발행하지 않는다. 확정 후 어느 쪽이 탈퇴해도 지연된 이벤트를 처리한다. 알림 서비스는 `member.profile.v1`을 구독하거나 현재 회원 상태를 조회하지 않는다. 행위자 프로필 없이도 저장한 문구를 표시한다. 탈퇴를 이유로 기존 알림을 삭제하지 않으며 탈퇴 회원의 미읽음 알림과 식별자 보관 기간은 후속 정책으로 남긴다.

- `member.follow.v1`의 키와 본문은 UTF-8이다. 본문은 JSON 객체 한 개이며 `eventId`는 UUID, `occurredAt`은 UTC 오프셋이 포함된 날짜·시간이다. Kafka 키, `aggregateUuid`, `payload.followerUuid`는 같은 소문자 표준 UUID 문자열이어야 한다. `payload.followingUuid`는 수신자 UUID다.
- `eventType`이 `member.follow.followed`이면 행위자와 수신자를 각각 `followerUuid`, `followingUuid`로 매핑한다. `member.follow.unfollowed`도 같은 검증을 거쳐 오프셋만 커밋한다. 미지원 유형, 필수값 누락, 키 불일치 등은 재시도 없이 `member.follow.v1.dlt`로 보낸다. [소비 실패와 재처리](#소비-실패와-재처리)

팔로우 리스너는 `CreateFollowNotificationUseCase.create(eventId, actorUuid, recipientUuid)`를 호출한다. 행위자와 수신자가 같으면 저장을 건너뛴다. 최초 호출은 수신자와 이벤트 ID의 중복 판정 기록과 미읽음 `FOLLOW` 알림 한 건을 같은 트랜잭션에 저장한다. 내용은 “새 팔로워가 있습니다.”이며 이동 대상은 `target=null`이다.

같은 수신자와 이벤트 ID로 다시 호출하면 기존 UUID와 최초 읽음 시각을 유지한다. 정리한 알림도 다시 만들지 않는다. 재팔로우는 새 이벤트 ID로 한 건을 추가한다. 저장에 실패하면 중복 판정 기록도 롤백한다. 최초 저장이 커밋된 뒤에만 수신자에게 생성 신호를 보낸다.

## Kafka 댓글 등록 이벤트

[댓글 서비스 발행 계약](https://github.com/louie-kury/KGB-comment-service/blob/c17dc6333517c8bedcaf7c899d36950a6e21a647/deploy/README.md#댓글-등록-이벤트)에 따라 `comment.post-comment.v2`만 구독한다. 기본 그룹은 `notification-comment-created-v2`, 실패 토픽은 `comment.post-comment.v2.dlt`다. [단독 전환 합의](https://github.com/louie-kury/KGB-comment-service/issues/18#issuecomment-7624317527)에 따라 v1 잔여 이벤트는 소비하거나 복구하지 않는다.

키는 생성된 댓글의 소문자 표준 UUID를 UTF-8로 인코딩한 값이다. 본문의 `aggregateUuid`, `payload.commentUuid`와 정확히 일치해야 한다. 본문은 UTF-8 JSON 객체로, 아래 예시의 `eventType`, UUID인 `eventId`, 오프셋을 포함한 ISO 8601 시각 `occurredAt`, `aggregateUuid`와 `payload` 객체가 필수다. 생산자는 재발행 시 기존 이벤트 ID와 본문을 유지한다.

`payload`에서 `postUuid`, `commentUuid`, `commentAuthorUuid`는 필수 UUID다. `parentCommentUuid`를 생략하면 실패한다. 명시적 `null`과 UUID를 다음과 같이 구분한다.

| `parentCommentUuid` | 필수 수신자 UUID | 유형과 표시 문구 |
| --- | --- | --- |
| `null` | `postAuthorUuid` | `COMMENT` · 새 댓글 · 게시글에 새 댓글이 달렸습니다. |
| 직계 부모 댓글 UUID | `parentCommentAuthorUuid` | `REPLY` · 새 답글 · 댓글에 새 답글이 달렸습니다. |

다음 대댓글 예시의 Kafka 키는 `fc621f53-92d5-4a83-be2e-75099da1de34`다.

```json
{
  "eventType": "comment.post-comment.created",
  "eventId": "d6403ab1-2aa5-4699-8e48-d427b5dace92",
  "aggregateUuid": "fc621f53-92d5-4a83-be2e-75099da1de34",
  "occurredAt": "2026-12-11T03:00:00.123456Z",
  "payload": {
    "postUuid": "a5165580-295f-4898-8827-949d589861a5",
    "commentUuid": "fc621f53-92d5-4a83-be2e-75099da1de34",
    "commentAuthorUuid": "18243df3-54bc-4429-badf-44141ab7f0a2",
    "parentCommentUuid": "8a348248-303d-4f97-9e0f-5339e9d0a47c",
    "parentCommentAuthorUuid": "83eac7dd-3bef-4619-86f6-09563a07cfbb"
  }
}
```

대댓글은 깊이와 관계없이 직계 부모 작성자만 수신한다. 수신자가 `commentAuthorUuid`와 같으면 저장 없이 소비를 완료한다. 두 유형 모두 최초 저장 시 새 알림 UUID와 UTC 저장 시각, `target_type=POST`, `target_uuid=postUuid`, `read_at=NULL`을 쓴다. 같은 수신자·이벤트 ID를 다시 받으면 기존 알림과 읽음 시각을 보존한다. 읽은 알림이 이미 삭제됐다면 중복 판정 키로 재생성을 막는다.

## Kafka 좋아요 확정 이벤트

| 대상 | 원본과 DLT | 이벤트 유형 | Kafka 키와 `aggregateUuid` | 소비 그룹 |
| --- | --- | --- | --- | --- |
| 게시글 즉시·배치 | `board.post-like.v1` / `board.post-like.v1.dlt` | `board.post-like.confirmed` | 게시글 UUID | `notification-post-like-v1` |
| 댓글·대댓글 | `comment.comment-like.v1` / `comment.comment-like.v1.dlt` | `comment.comment-like.confirmed` | 좋아요가 달린 댓글·대댓글 UUID | `notification-comment-like-v1` |

- 본문은 UTF-8 JSON 객체다. Kafka 키와 `aggregateUuid`는 같은 소문자 표준 UUID 문자열이다. `eventId`는 UUID, `occurredAt`은 `Z`로 끝나는 UTC 시각이다. `payload.actorUuid`는 누른 회원 UUID, `payload.authorUuid`는 좋아요가 달린 대상의 작성자 UUID다. 댓글·대댓글 이벤트의 `payload.postUuid`는 원글 UUID다.
- 생산자는 좋아요 관계가 새로 만들어질 때 확정 이벤트를 기록하고 재발행 시 기존 키와 `eventId`를 사용한다. 알림 서비스는 행위자와 대상 작성자가 같은 이벤트에서 알림을 저장하거나 SSE를 보내지 않는다. 취소 확정 후 다시 좋아요를 등록하면 새 이벤트로 처리한다. [게시판 #49](https://github.com/louie-kury/KGB-board-service/issues/49) · [댓글 #24](https://github.com/louie-kury/KGB-comment-service/issues/24) · [알림 #50](https://github.com/louie-kury/KJM-notification-service/issues/50)
- 게시글은 `POST_LIKE`와 **게시글에 새 좋아요가 달렸습니다.**, 댓글·대댓글은 `COMMENT_LIKE`와 **댓글에 새 좋아요가 달렸습니다.**를 사용한다. 공통 제목은 **새 좋아요**다. `target.type`은 `POST`, `target.id`는 원글 UUID다. 최초 미읽음 저장이 커밋되면 수신자에게 SSE 변경 신호를 보낸다. 같은 수신자와 `eventId`의 재전달은 추가 저장과 SSE가 없다.
- 두 구독의 기본값은 비활성이다. 전역 `NOTIFICATION_KAFKA_ENABLED`와 구독별 `NOTIFICATION_KAFKA_POST_LIKE_ENABLED` 또는 `NOTIFICATION_KAFKA_COMMENT_LIKE_ENABLED`가 모두 `true`여야 해당 구독이 시작된다. 커밋 오프셋이 없으면 `earliest`로 읽는다. 공유 dev는 향후 발행 시 보존된 누적 이벤트를 모두 처리한다.
- 운영에서는 활성화 전에 원본·DLT의 동일 파티션 수, 생산자 원본 쓰기, 소비자 원본 읽기·그룹 사용·DLT 쓰기 권한과 보존 기간을 확인한다. 게시판과 댓글 배포의 기본값은 확정 이벤트 발행 중지다. 알림 운영 배포 설정은 전역 Kafka 플래그만 전달하므로 이 설정으로 배포 시 두 좋아요 구독은 기본값이 적용된다. 운영 발행과 소비 활성화, 누적분 처리 시점은 별도 합의 후 확인한다.

## 소비 실패와 재처리

| 조건 | 처리 |
| --- | --- |
| 저장·중복 처리·자기 댓글·자기 대댓글·자기 팔로우·언팔로우·자기 좋아요 제외 성공 | 저장 시에는 DB 커밋 후, 제외 시에는 처리 완료 후 수동 ACK로 오프셋을 커밋한다. |
| DB 처리 성공 후 ACK 실패 | 오프셋 커밋 실패로 처리하고 1초 간격으로 재처리를 시도한다. 이 실패는 DLT로 보내지 않는다. 저장 후 재수신해도 기존 행이 유지된다. |
| 일시적 DB 장애 | 원본 오프셋을 미커밋 상태로 유지하고 최초 시도 뒤 1초 간격으로 최대 세 번 재시도한다. 이후에도 실패하면 DLT로 보낸다. |
| 정상 엔벨로프의 미지원 좋아요 이벤트 유형 | 저장과 SSE 없이 수동 ACK로 오프셋을 커밋한다. |
| 잘못된 본문·키, 댓글 등록·팔로우의 미지원 이벤트 유형 또는 영구 저장 실패 | 원본 키·본문과 원본 토픽·파티션·오프셋 및 오류 유형을 담은 레코드를 같은 파티션 번호의 DLT에 보낸다. |
| DLT 발행 결과 | 브로커의 DLT 발행 성공을 확인한 뒤 원본 오프셋을 커밋한다. 발행 실패 시 원본 오프셋은 미커밋 상태로 남는다. 발행 성공과 오프셋 커밋 사이에 중단되면 DLT 레코드가 중복될 수 있다. |

DLT를 재처리할 때는 원인을 먼저 해결한 다음 이벤트의 기존 `eventId`와 Kafka 키를 유지해 원본 토픽에 발행한다. 입력이 손상돼 식별자를 알 수 없으면 생산자 원본을 확인한다. 오프셋과 MySQL 저장 결과를 대조해 재처리 결과를 확인한다. [로컬 기동과 통합 테스트](../README.md#kafka-댓글-및-팔로우-소비-기동)

## 원본과 조회 모델

댓글·대댓글 작성, 팔로우와 좋아요 알림을 생성할 때 JDBC로 중복 판정 키를 먼저 등록하고 같은 트랜잭션에서 Spring Data JPA로 알림을 저장한다. 키가 이미 있으면 생성을 건너뛰고, 알림 저장이 실패하면 키 등록도 롤백한다.

목록·단건 조회, 건수 집계, 개별 읽음 처리와 모두 읽음 대상 ID 조회에는 JPA를 사용한다. 목록의 시작 위치가 `Integer.MAX_VALUE`를 넘으면 JDBC로 조회한다. 모두 읽음의 ID 순서 갱신과 읽은 알림의 배치 삭제에도 JDBC를 사용한다.

| 테이블 | 역할과 제약 |
| --- | --- |
| `svc_notification.notification` | 내부 PK는 `id`다. 외부 `notificationId`는 고유한 `uuid`를 사용한다. `recipient_uuid`·`event_id`는 필수이며 조합이 고유하다. 생산자 테이블을 참조하는 FK는 없다. `read_at`은 NULL 허용이며 NULL은 미읽음을 뜻한다. 수신함 인덱스는 `(recipient_uuid, read_at, created_at)`이고 정리 인덱스는 `(read_at, id)`다. |
| `svc_notification.notification_event_receipt` | 알림이 정리된 뒤에도 중복 생성 방지에 쓰는 `(recipient_uuid, event_id)` 복합 PK를 보관한다. |
| `svc_notification.outbox` | 내부 이벤트 발행을 위한 트랜잭셔널 outbox다. `event_id`는 고유하며 `occurred_at`과 NULL을 허용하는 `published_at`을 기록한다. 재시도와 수동 처리 상태의 저장 구조는 운영 단계에서 정한다. |
| `vet_query.q_notification` | 조회용 모델이다. PK는 `notification_uuid`이며 `read_at`이 NULL이면 생성 컬럼 `is_unread`가 1이다. 원본과 조회 모델의 동기화 방식과 사용 시점은 D15에서 결정한다. |

원본 ERD의 `target_type`과 `target_uuid`는 모두 NOT NULL이다. 후속 정책은 두 값이 함께 존재하거나 함께 NULL이 되도록 하는 것으로 합의돼 있다. 대상이 없으면 API는 `target: null`을 반환한다. 실제 마이그레이션과 공통 ERD 정합화는 아래에서 추적한다. [원본 ERD](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/erd/svc_notification.md) · [조회 모델 ERD](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/erd/vet_query.md)

## 남은 결정과 검증

| 항목 | 결정 또는 확인 시점 |
| --- | --- |
| D15 | 읽음 경합, 모두 읽음 범위, 같은 생성 시각의 정렬 기준을 본인 알림함에 반영했다. 첫 댓글 이벤트 ID 발급·재발행 규칙은 위 Kafka 계약에 정리했다. 단일 인스턴스의 내부 인증 만료와 연결 유지·변경 신호 형식은 실시간 구독 절을 따른다. 조회 모델 동기화는 후속 단계에서 확인한다. |
| D18 | 마이그레이션 전에 필수 값·유일 키·인덱스와 대상 컬럼의 묶음 제약을 대조한다. |
| Q06·Q24·Q26 | 타인 ID 접근, 내 알림함의 목록·읽음·미읽음 일치, 이벤트별 수신자와 중복 방지, 재팔로우·언팔로우, SSE 재연결·보관·재처리를 각 구현 단계에서 확인한다. |

## 공통 계약 변경 추적

공통 PRD·API·ERD의 수정은 `louie-kury-document`에서 관리한다. 서비스에서 변경 후보를 발견하면 원본 파일과 절, 현재 계약, 제안 변경, 영향받는 서비스와 검증 항목, 팀 합의 상태를 여기에 기록한다. 팀 합의 후 공통 문서 저장소의 별도 PR에 반영하고 그 링크를 여기에 추가한다.

| 원본 문서와 절 | 현재 계약과 반영할 변경 | 영향과 검증 | 합의 및 공통 PR |
| --- | --- | --- | --- |
| [원본 ERD의 테이블 및 후속 정책](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/erd/svc_notification.md#모델과-후속-정책의-차이) · [알림 API 요청·응답 모델](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md#요청응답-모델) | 원본 테이블은 대상 두 컬럼에 NOT NULL을 요구한다. 후속 합의에 맞춰 두 컬럼이 모두 값이 있거나 모두 NULL이도록 공통 ERD를 정합화한다. | 알림 저장·마이그레이션과 대상 없는 알림의 API 응답에 영향을 준다. MySQL에서 두 NULL과 두 값의 허용, 한쪽만 NULL인 행의 거부, HTTP에서 `target: null`을 확인한다. | 대상 선택 정책 합의 완료. 마이그레이션 반영과 공통 ERD 정합화 PR은 후속 단계에서 추적한다. |
| [알림 API 미정 항목](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md#미정-항목) | 첫 댓글 이벤트의 ID는 생산자가 발급하고 재발행·재처리에서 재사용한다. 토픽·키·필드·실패 규칙은 위 Kafka 계약에 기록했다. | 댓글 생산 서비스와 알림 서비스의 연동 및 재발행·중복 검증에 적용한다. | [이슈 #11](https://github.com/louie-kury/KJM-notification-service/issues/11) 범위. 공유 브로커 적용과 공통 문서 반영은 후속 단계에서 추적한다. |
| [PRD NTF-01](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/prd.md#68-알림--ntf) · [알림 API](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md) | 읽은 알림 정리 기준을 최초 읽은 시각부터 24시간으로, 내부 outbox 대기를 직전 실패 후 10초·1분·5분으로 정했다. | [이슈 #20](https://github.com/louie-kury/KJM-notification-service/issues/20)은 정리와 재수신 중복 방지를 다룬다. 내부 outbox 발행과 재처리는 후속 이슈에서 검증한다. | 팀 합의 및 별도 공통 문서 PR 반영 대기. |

[개발 워크플로우](WORKFLOW.md) · [README로 돌아가기](../README.md)
