# notification-service 배포 가이드

알림을 다룹니다.

공통 절차는 [서비스별 배포 가이드](https://github.com/louie-kury/louie-kury-document/blob/dev/docs/deploy/서비스별-배포-가이드.md)에 있습니다.

## 이 서비스

| 항목 | 값 |
| --- | --- |
| 저장소 | `KJM-notification-service` |
| Compose 서비스 이름 | `notification-service` |
| 컨테이너 이름 | `notification-service` |
| 이미지 | `DOCKER_USERNAME/notification` 또는 변수 `IMAGE_REPOSITORY` |
| 포트 | 호스트 포트 없음 |
| 개발 배포 | `dev` 브랜치 push, Environment `dev` |
| 운영 배포 | `main` 브랜치 push, Environment `prod` |

## 설정을 바꾸는 방법

`deploy/service.yml`은 배포 단계에서 환경변수로 전달한 값을 컨테이너 설정에 사용합니다. 비밀번호는 GitHub Actions Environment Secret으로 관리합니다.

배포 단계에서 값이 전달되지 않으면 `:-`로 지정한 기본값을 사용합니다. `:?`로 지정한 필수 값이 없으면 배포 설정 해석이 실패합니다.

이 서비스의 변수는 `SPRING_PROFILES_ACTIVE`입니다. 비밀값으로 채우는 이름은 `DATA_SERVER_HOST`, `MYSQL_PORT`, `JWT_SECRET`, `INTERNAL_AUTH_SECRET`, `REMOTE_DB_USER`, `REMOTE_DB_PASSWORD`입니다. 개발 환경에서 Gateway 내부 인증을 연동할 때는 `NOTIFICATION_INTERNAL_TOKEN_SECRET`도 설정합니다.

배포는 이 저장소의 `deploy/service.yml` 만 사용하고, 네트워크 `louiekury-network` 에 붙습니다. 프로젝트 이름은 `deploy-service` 입니다. 바꾸려면 변수 `COMPOSE_PROJECT_NAME`, `DOCKER_NETWORK` 를 둡니다.

## 개발 내부 토큰 Secret 전환

GitHub Actions Environment `dev`의 `NOTIFICATION_INTERNAL_TOKEN_SECRET`에 Gateway가 실제 서명에 쓰는 키 원문을 저장합니다. 기존 `deploy-dev` 배포 단계는 이 Secret을 환경변수로 읽고 `deploy/service.yml`을 통해 알림 컨테이너에 전달합니다. 운영 워크플로의 배포 단계는 이 Secret을 전달하지 않습니다. [키 입력과 검증 규칙](../docs/notification.md#gateway-내부-신원)

`dev`에 PR을 머지하면 자동으로 이미지가 게시되고 개발 배포가 시작됩니다. 머지 전에 배포 담당자와 적용할 이미지 커밋·태그 및 Secret 교체 시점을 맞춰 새 이미지에 원문이 전달되도록 합니다. Base64 방식을 쓰는 이전 이미지로 롤백할 때는 같은 유효 키의 Base64 값과 이전 이미지를 한 쌍으로 복원합니다. 두 설정의 적용 순서를 보장할 수 없으면 개발 반영을 보류합니다.

## 배포 확인

Actions에서 대상 커밋의 개발 PC 배포 또는 운영 EC2 배포가 성공했는지 확인합니다. 개발 환경에서 Gateway와 알림의 키 바이트 일치 여부를 확인한 뒤, 승인된 계정으로 로그인하고 `GET /notification-service/api/notifications/unread-count`가 `200`과 숫자 `data.unreadCount`를 반환하는지 확인합니다. 검증 기록에는 Secret과 토큰 대신 일치 여부와 응답 결과를 남깁니다.
