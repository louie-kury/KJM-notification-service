# KJM-notification-service

로그인한 사용자의 알림함을 제공하는 서비스다. 댓글·대댓글·팔로우·신고 검토 완료 이벤트에서 수신자를 정해 알림을 생성한다. 사용자는 자신의 알림과 미읽음 수를 조회하고 읽음 처리한다. 서비스 ID와 Eureka 등록명은 `notification-service`다.

## 현재 단계

초기 커밋 `f688b78`에는 README만 있다. [이슈 #1](https://github.com/louie-kury/KJM-notification-service/issues/1)에서 개발 문서를 정리한다. 다음 단계에서는 새 클론에서 빈 MySQL에 마이그레이션을 적용하고 Spring 서비스와 개발용 Swagger를 기동한다.

## 개발 문서

- [작업 규칙](AGENTS.md)
- [개발 워크플로우](docs/WORKFLOW.md)
- [NTF-01 알림 정책과 ERD](docs/notification.md)

공통 계약은 팀 문서 `dev@42d8fb94`를 기준으로 한다. [PRD](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/prd.md#68-알림--ntf) · [알림 API](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md) · [백엔드 컨벤션](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/convension/BACKEND_CODE_CONVENTIONS.md)
