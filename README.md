# KJM-notification-service

사용자가 자신의 알림과 미읽음 수를 조회하고 읽음 처리하는 서비스다. 서비스 ID와 Eureka 등록명은 `notification-service`다.

## 현재 단계

3단계에서 Flyway V1의 `notification` 테이블을 사용해 본인 알림 목록, 미읽음 수, 개별 읽음, 모두 읽음 API를 제공한다. 이슈 #7에서는 Eureka 등록과 Gateway가 전달하는 내부 신원의 수신 검증을 추가했다. 실제 Auth 로그인과 Gateway 경유 검증은 Gateway 설정이 준비되면 진행한다. [알림함 이슈 #5](https://github.com/louie-kury/KJM-notification-service/issues/5) · [Gateway 연동 이슈 #7](https://github.com/louie-kury/KJM-notification-service/issues/7)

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

## Docker Compose 기동

Docker Compose와 기존 MySQL·Eureka를 준비한다. MySQL에는 [로컬 기동](#로컬-기동) 절차에 따라 별도 개발 스키마와 계정을 준비한다. 연결 주소는 컨테이너에서 접근할 수 있어야 한다.

저장소 루트의 PowerShell에서 Docker 호스트의 IPv4 주소와 사용 가능한 포트를 지정한다. Gateway는 이 주소와 포트로 접속한다. Eureka 주소와 MySQL 접속값은 실행 환경에 맞게 입력한다.

```powershell
$env:NOTIFICATION_HOST_IP = Read-Host 'Gateway에서 접근할 Docker 호스트 IPv4 주소'
$env:NOTIFICATION_PORT = '18080'
$env:EUREKA_SERVER_URL = Read-Host 'Eureka 서버 URL (http://호스트:8761/eureka/)'
$env:SPRING_DATASOURCE_URL = Read-Host 'MySQL JDBC URL (jdbc:mysql://호스트:3306/스키마)'
$env:SPRING_DATASOURCE_USERNAME = Read-Host 'MySQL 계정'
$env:SPRING_DATASOURCE_PASSWORD = [Net.NetworkCredential]::new(
    '', (Read-Host 'MySQL 비밀번호' -AsSecureString)
).Password
try {
    docker compose config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Compose 설정을 확인하세요.' }
    docker compose up -d --build notification-service
    if ($LASTEXITCODE -ne 0) { throw '알림 컨테이너 기동에 실패했습니다.' }
    docker compose ps notification-service
    docker compose logs --tail 100 notification-service
} finally {
    Remove-Item Env:SPRING_DATASOURCE_PASSWORD -ErrorAction SilentlyContinue
}
```

Compose는 Eureka 등록을 켜고 컨테이너와 호스트에서 같은 포트를 사용한다. Gateway 연동 환경에서는 기동 전에 `NOTIFICATION_INTERNAL_TOKEN_SECRET`을 주입한다. 키 준비는 [Eureka 등록과 Gateway 신원](#eureka-등록과-gateway-신원)을 참고한다.

대시보드 또는 아래 명령으로 `NOTIFICATION-SERVICE`의 인스턴스가 `UP`이고 등록 주소·포트가 지정한 값과 일치하는지 확인한다.

```powershell
$registrationUrl = $env:EUREKA_SERVER_URL.TrimEnd('/') + '/apps/NOTIFICATION-SERVICE'
curl.exe -fsS -H 'Accept: application/json' $registrationUrl
```

Gateway가 실행되는 호스트에서 등록 주소와 포트의 `/api/notifications/unread-count`에 직접 요청하면, 인증 정보가 없는 요청은 `401`을 반환해야 한다.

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

## Eureka 등록과 Gateway 신원

1. 격리 Eureka 서버를 기동한다. 위 로컬 기동 절차의 `bootRun` 실행 전에 다음 설정을 추가한다. Eureka 등록은 기본 비활성이며, 로컬 Eureka 주소가 다르면 URL을 바꾼다. Gateway가 접속할 수 있는 알림 서비스 주소를 사용한다.

   ```powershell
   $env:NOTIFICATION_EUREKA_ENABLED = 'true'
   $env:EUREKA_SERVER_URL = 'http://127.0.0.1:8761/eureka/'
   ```

2. 앱이 기동한 뒤 레지스트리에서 `NOTIFICATION-SERVICE`의 인스턴스 상태가 `UP`인지 확인한다.

   ```powershell
   curl.exe -fsS -H 'Accept: application/json' http://127.0.0.1:8761/eureka/apps/NOTIFICATION-SERVICE
   ```

3. Gateway 연동 환경에서는 Gateway가 알림 서비스용 서명에 사용하는 32바이트 키를 Base64로 인코딩해 `NOTIFICATION_INTERNAL_TOKEN_SECRET`으로 주입한다. 키가 비어 있으면 알림함 API는 `401 UNAUTHORIZED`를 반환하며, 설정한 키가 유효하지 않으면 앱 기동이 실패한다. [내부 신원 수신 계약](docs/notification.md#gateway-내부-신원)

## 알림함 통합 테스트

1. 격리된 로컬 MySQL 8.4.13에 `notification_test_inbox`처럼 이름이 `notification_test_`로 시작하는 전용 빈 DB를 준비한다. 테스트 계정에 해당 DB의 `SELECT`, `INSERT`, `UPDATE`, `DELETE`, `CREATE`, `ALTER`, `INDEX` 권한을 부여한다. 읽음 경합을 확인하려면 `performance_schema.data_locks`와 `performance_schema.data_lock_waits`의 `SELECT` 권한도 필요하다.
2. PowerShell에서 테스트 환경 변수를 지정하고 실행한다. DB명·포트·계정은 준비한 환경에 맞춘다.

   ```powershell
   $env:NOTIFICATION_TEST_JDBC_URL = 'jdbc:mysql://127.0.0.1:3306/notification_test_inbox'
   $env:NOTIFICATION_TEST_DB_USER = 'notification_test'
   $env:NOTIFICATION_TEST_DB_PASSWORD = [Net.NetworkCredential]::new(
       '', (Read-Host '테스트 MySQL 비밀번호' -AsSecureString)
   ).Password
   try {
       .\gradlew.bat --no-daemon clean check bootJar
   } finally {
       Remove-Item Env:NOTIFICATION_TEST_DB_PASSWORD -ErrorAction SilentlyContinue
   }
   ```

`NOTIFICATION_TEST_JDBC_URL`을 지정하면 통합 테스트가 V1을 적용하고 루프백 HTTP 서버에 테스트 키로 서명한 JWT를 보낸다. 서비스의 내부 신원 검증을 거쳐 두 계정 격리, 유효하지 않은 신원에 대한 401, 페이지 경계, 동일한 404, 최초 읽음 시각, 동시 읽음·신규 커밋·롤백을 HTTP와 DB에서 확인한다.

`NOTIFICATION_TEST_JDBC_URL`을 지정하지 않으면 DB·HTTP 통합 테스트를 건너뛰고 기본 `check`는 단위·회귀 테스트만 실행한다.

## 개발 문서

- [작업 규칙](AGENTS.md)
- [개발 워크플로우](docs/WORKFLOW.md)
- [NTF-01 알림 정책과 ERD](docs/notification.md)

공통 계약은 팀 문서 `dev@42d8fb94`를 기준으로 한다. [PRD](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/prd.md#68-알림--ntf) · [알림 API](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md) · [백엔드 컨벤션](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/convension/BACKEND_CODE_CONVENTIONS.md)
