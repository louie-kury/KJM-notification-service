# KJM-notification-service

로그인한 사용자의 알림함을 제공하는 서비스다. 댓글·대댓글·팔로우·신고 검토 완료 이벤트에서 수신자를 정해 알림을 생성한다. 사용자는 자신의 알림과 미읽음 수를 조회하고 읽음 처리한다. 서비스 ID와 Eureka 등록명은 `notification-service`다.

## 현재 단계

2단계에서 `notification-service`의 로컬 기동 기반을 구성한다. Flyway V1은 알림 테이블 `notification`, 수신함 인덱스, 알림 UUID와 수신자·이벤트 유일 키를 만든다. 이동 대상의 타입·UUID는 두 값이 함께 있거나 함께 비어 있어야 한다. 알림 API와 outbox는 후속 단계에서 구현한다. [로컬 기동 이슈 #3](https://github.com/louie-kury/KJM-notification-service/issues/3) · [선행 문서 PR #2](https://github.com/louie-kury/KJM-notification-service/pull/2)

## 로컬 기동

JDK 17과 MySQL 8.4.13을 준비한다. 프로젝트는 Spring Boot 4.1.2를 사용하며, 포함된 Gradle Wrapper가 Gradle 9.9.2를 실행한다.

1. 격리된 로컬 MySQL에서 관리자로 빈 데이터베이스를 만들고, 미리 만든 로컬 접속 사용자에게 해당 데이터베이스 권한을 부여한다. 아래의 사용자와 접속 호스트는 로컬 계정에 맞춰 바꾼다.

   ```sql
   CREATE DATABASE svc_notification CHARACTER SET utf8mb4;
   GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX
       ON `svc\_notification`.* TO 'notification_local'@'127.0.0.1';
   ```

2. 저장소 루트의 새 PowerShell에서 빌드·테스트를 실행한다.

   ```powershell
   .\gradlew.bat check bootJar
   ```

3. 같은 PowerShell에서 DB 환경 변수와 프로필을 지정하고 기동한다. 비밀번호는 프롬프트에서 입력한다.

   ```powershell
   $env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:3306/svc_notification'
   $env:SPRING_DATASOURCE_USERNAME = 'notification_local'
   $env:SPRING_DATASOURCE_PASSWORD = [Net.NetworkCredential]::new(
       '', (Read-Host '로컬 MySQL 비밀번호' -AsSecureString)
   ).Password
   $env:SPRING_PROFILES_ACTIVE = 'local'
   $env:SERVER_ADDRESS = '127.0.0.1'
   try {
       .\gradlew.bat bootRun
   } finally {
       Remove-Item Env:SPRING_DATASOURCE_PASSWORD -ErrorAction SilentlyContinue
   }
   ```

   HTTP 기본 포트는 8080이다. 포트가 사용 중이면 `SERVER_PORT`를 지정하고 확인 URL도 같은 포트로 바꾼다.

## 기동 확인

- `local`·`dev` 프로필에서는 [Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html)와 [OpenAPI JSON](http://127.0.0.1:8080/v3/api-docs)이 열린다.
- 첫 기동 후 아래 쿼리를 실행하고, 같은 DB에 앱을 재기동한 뒤 결과를 비교한다. 성공한 V1이 한 건이며 설치 순서·체크섬과 테이블 정의가 같아야 한다.

  ```sql
  SELECT installed_rank, version, checksum, success
  FROM svc_notification.flyway_schema_history
  WHERE version = '1';
  SHOW CREATE TABLE svc_notification.notification;
  ```

- 프로필을 지정하지 않거나 `prod`를 사용하면 Swagger UI와 OpenAPI 경로에서 404가 나와야 한다. `local,prod` 또는 `dev,prod`로도 같은 결과를 확인한다.

## 개발 문서

- [작업 규칙](AGENTS.md)
- [개발 워크플로우](docs/WORKFLOW.md)
- [NTF-01 알림 정책과 ERD](docs/notification.md)

공통 계약은 팀 문서 `dev@42d8fb94`를 기준으로 한다. [PRD](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/prd.md#68-알림--ntf) · [알림 API](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md) · [백엔드 컨벤션](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/convension/BACKEND_CODE_CONVENTIONS.md)
