# KJM-notification-service

사용자가 자신의 알림과 미읽음 수를 조회하고 읽음 처리하는 서비스다. 서비스 ID와 Eureka 등록명은 `notification-service`다.

## 현재 단계

3단계에서 `notification` 테이블을 사용해 본인 알림 목록, 미읽음 수, 개별 읽음, 모두 읽음 API를 제공한다. 이슈 #7에서는 Eureka 등록과 Gateway가 전달하는 내부 신원의 수신 검증을 추가했다. [알림함 이슈 #5](https://github.com/louie-kury/KJM-notification-service/issues/5) · [Gateway 연동 이슈 #7](https://github.com/louie-kury/KJM-notification-service/issues/7)

5단계에서는 Kafka에서 댓글 v2 이벤트를 읽어 최상위 댓글은 게시글 작성자에게, 대댓글은 직계 부모 댓글 작성자에게만 알림을 저장한다. Kafka 소비는 기본 비활성이다. [댓글 이벤트 계약](docs/notification.md#kafka-댓글-등록-이벤트) · [이슈 #33](https://github.com/louie-kury/KJM-notification-service/issues/33)

멤버 서비스가 확정한 팔로우를 Kafka에서 받아 상대방의 알림을 생성한다. 언팔로우는 알림을 만들지 않는다. [팔로우 알림 정책](docs/notification.md#팔로우-알림-생성) · [이슈 #39](https://github.com/louie-kury/KJM-notification-service/issues/39)

게시글·댓글·대댓글의 좋아요 확정 이벤트를 소비해 대상 작성자에게 미읽음 알림을 저장한다. [좋아요 이벤트 계약](docs/notification.md#kafka-좋아요-확정-이벤트) · [이슈 #50](https://github.com/louie-kury/KJM-notification-service/issues/50)

6단계에서는 단일 알림 인스턴스에서 알림 생성·읽음 커밋 후 본인의 열린 연결에 SSE 신호를 보낸다. 격리된 로컬 Gateway와 Auth에서 두 계정으로 로그인해 수신자 분리, 30초 연결 유지, 내부 토큰 만료 종료와 재접속 후 재조회를 확인했다. 갱신된 액세스 토큰으로 다시 연결하는 검증은 AUTH-003 배포 후 진행한다. [SSE 사용법](docs/notification.md#실시간-구독) · [이슈 #17](https://github.com/louie-kury/KJM-notification-service/issues/17)

7단계에서는 최초 읽은 시각부터 UTC 기준 24시간이 지난 알림을 정리한다. 기존 알림의 수신자·이벤트 키는 `notification_event_receipt`에 이관해 정리 후 같은 이벤트가 들어와도 알림이 다시 생성되지 않게 한다. [이슈 #20](https://github.com/louie-kury/KJM-notification-service/issues/20)

## 로컬 기동

JDK 17과 MySQL 8.4.13을 준비한다. 프로젝트는 Spring Boot 4.1.2를 사용하며, 포함된 Gradle Wrapper가 Gradle 9.9.2를 실행한다.

1. 격리된 로컬 MySQL에서 관리자로 `svc_notification`을 만들고 팀 공용 저장소의 알림 스키마 SQL을 적용한다. 설치 결과는 `notification`, `notification_event_receipt`와 [기동 확인](#기동-확인)의 제약·인덱스를 포함해야 한다. 앱의 로컬 접속 계정에는 아래 데이터 읽기·쓰기 권한을 부여한다. 사용자와 접속 호스트는 로컬 계정에 맞춘다. [팀 공용 저장소](https://github.com/louie-kury/docker-compose)

   ```sql
   CREATE DATABASE svc_notification CHARACTER SET utf8mb4;
   GRANT SELECT, INSERT, UPDATE, DELETE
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

   HTTP 기본 포트는 8080이다. 포트가 사용 중이면 `SERVER_PORT`를 지정하고 확인 URL도 같은 포트로 바꾼다. Eureka 없이 단독 기동할 때는 `bootRun` 전에 `$env:NOTIFICATION_EUREKA_ENABLED = 'false'`를 지정한다.

## 기동 확인

- [OpenAPI JSON](http://127.0.0.1:8080/api/docs)은 프로필 지정 없이 열린다. 서비스의 독립 [Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html)는 `local`·`dev` 프로필에서 열린다.
- 알림 스키마는 팀 공용 저장소의 SQL로 관리한다. Hibernate의 스키마 자동 변경은 `spring.jpa.hibernate.ddl-auto=none`으로 끄고, 기동 검사는 JDBC로 수행한다. 앱은 기동 중 두 테이블의 구조·키, `(read_at, id)` 정리 인덱스, 기존 알림의 중복 방지 키 누락 0건을 읽기 전용으로 확인한다. 검사를 통과하면 `Verified the externally managed notification schema` 로그를 남긴다. 필요한 구조나 중복 방지 키가 빠져 있으면 기동을 중단한다. 아래 쿼리로 실제 테이블 정의를 확인한다.

  ```sql
  SHOW CREATE TABLE svc_notification.notification;
  SHOW CREATE TABLE svc_notification.notification_event_receipt;
  ```

- 운영에는 `prod` 프로필을 적용한다. 운영에서는 `/api/docs`와 Swagger UI가 모두 `404`를 반환한다. `local,prod`와 `dev,prod`에도 같은 정책을 적용한다.

## Eureka 등록과 Gateway 신원

### IDE에서 실행

1. IDE 실행 구성에서 JDK 17과 메인 클래스 `com.louiekury.notification.NotificationApplication`을 선택한다.
2. 아래 실행 환경 변수를 설정한다. MySQL의 스키마와 계정은 [로컬 기동](#로컬-기동)의 전용 개발 DB 준비 절차를 따른다. 비밀번호는 개인 실행 환경에서 입력한다.

   | 변수 | 설정값 |
   | --- | --- |
   | `SPRING_PROFILES_ACTIVE` | `local` |
   | `SPRING_DATASOURCE_URL` | 격리된 개발 MySQL의 JDBC 주소 |
   | `SPRING_DATASOURCE_USERNAME` | 개발 DB 전용 계정 |
   | `SPRING_DATASOURCE_PASSWORD` | 개발 DB 계정 비밀번호 |
   | `EUREKA_SERVER_URL` | 개발 Eureka의 `/eureka/` 경로까지 포함한 주소 |

3. 실행한 뒤 Eureka 대시보드에서 `NOTIFICATION-SERVICE` 인스턴스가 `UP`인지 확인한다. Gateway 경유까지 검증할 때는 Gateway가 도달할 수 있는 호스트 주소를 `EUREKA_INSTANCE_HOSTNAME`으로 등록하고, 그 호스트에서 접근 가능한 인터페이스와 포트를 `SERVER_ADDRESS`와 `SERVER_PORT`로 설정한다. Eureka 등록과 실제 Auth 로그인·Gateway 경유 요청은 각각 확인한다.

### PowerShell에서 실행

1. 격리 Eureka 서버를 기동한다. Eureka 등록은 기본으로 활성화되며 기본 주소는 `http://localhost:8761/eureka/`다. 다른 주소를 사용할 때는 `bootRun` 전에 `EUREKA_SERVER_URL`을 설정한다. Gateway가 접속할 수 있는 알림 서비스 주소를 사용한다.

   ```powershell
   $env:EUREKA_SERVER_URL = 'http://127.0.0.1:8761/eureka/'
   ```

2. 앱이 기동한 뒤 레지스트리에서 `NOTIFICATION-SERVICE`의 인스턴스 상태가 `UP`인지 확인한다.

   ```powershell
   curl.exe -fsS -H 'Accept: application/json' http://127.0.0.1:8761/eureka/apps/NOTIFICATION-SERVICE
   ```

3. Gateway 연동 환경에서는 Gateway가 알림 내부 토큰 서명에 쓰는 키 원문을 `NOTIFICATION_INTERNAL_TOKEN_SECRET`으로 주입한다. 알림 서비스는 원문을 UTF-8 바이트로 읽는다. 값이 비어 있거나 설정되지 않으면 앱은 기동하고 알림함 API는 `401 UNAUTHORIZED`를 반환한다. 설정한 값이 UTF-8 기준 32바이트 미만이면 앱 기동이 실패한다. [내부 신원 수신 계약](docs/notification.md#gateway-내부-신원) · [개발 Secret 전환과 롤백](deploy/README.md#개발-내부-토큰-secret-전환)

## 팀 개발 서버 기동

팀 공용 Compose는 읽기 전용 배포 기준이다. 기존 이미지 태그와 환경변수에 알림 앱을 맞춘다. 배포할 커밋을 체크아웃한 뒤 JDK 17로 실행 JAR를 빌드한다. Dockerfile은 이 JAR를 Spring Boot 레이어로 나눠 이미지에 담는다.

```powershell
$revision = git rev-parse HEAD
.\gradlew.bat --no-daemon clean bootJar
if ($LASTEXITCODE -ne 0) { throw 'bootJar failed' }
docker build --label "org.opencontainers.image.revision=$revision" -t "benefried/notification-service:$revision" .
```

이미지 게시가 승인되면 레지스트리 담당자가 동일 이미지에 커밋 태그와 기존 Compose가 참조하는 태그를 게시한다. 서버에서 사용한 이미지의 커밋 또는 다이제스트를 기록한다.

기존 배포 설정에서 알림 서비스 정의가 활성 상태인지, MySQL URL이 `svc_notification`을 가리키는지, 등록 호스트와 포트가 같은 네트워크에서 접근 가능한지 읽기 전용으로 대조한다. 현재 노트북 사본의 알림 정의는 주석 상태이고 MySQL URL은 `svc_identity`를 가리킨다. 이 사본으로 팀 Compose 기동과 알림 개발 DB 검증은 차단 상태다. 실제 팀 개발 서버의 현재 설정과 알림 앱의 환경변수 호환은 확인이 필요하다.

Eureka 등록은 기본으로 활성화되며 팀 Compose가 사용하는 `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE`에서 등록 주소를 읽는다.

Gateway Swagger는 Eureka에 등록된 알림 서비스의 `/api/docs`를 `/notification-service/api/docs`로 제공한다. 개발 Compose에서는 Spring 프로필과 Swagger 환경변수 없이 문서를 읽을 수 있다. Gateway Swagger의 `Authorize`에는 Auth 액세스 토큰을 입력한다. 알림 서비스는 Gateway가 전달한 내부 신원으로 요청을 검증한다.

팀 개발 서버의 기존 Compose를 검증할 때는 서비스 정의와 설정을 읽기 전용으로 확인한다. 현재 실행 중인 알림 컨테이너가 있으면 상태를 조회한다.

```powershell
docker compose config --quiet
if ($LASTEXITCODE -ne 0) { throw 'Compose configuration failed' }
docker compose config --services
docker compose ps
```

- 새 앱의 기동을 확인하기 전에 DB 담당자가 팀 공용 저장소에서 승인된 변경 SQL을 `svc_notification`에 적용한다. 변경은 `notification_event_receipt` 생성, 기존 수신자·이벤트 키 이관, `notification`의 `(read_at, id)` 정리 인덱스 추가 순서다. 이관 시작부터 새 버전 전환 완료까지 구버전 앱의 알림 쓰기가 일시 중지되는 시점을 DB 담당자와 조율한다. [팀 공용 저장소](https://github.com/louie-kury/docker-compose)
- 이관 후 아래 조회가 `0`을 반환하는지, 대상의 테이블 정의가 준비됐는지 확인한다. 실제 서버에서 사용하는 이미지 태그와 다이제스트를 대조하고, 앱의 스키마 확인 로그를 확인한다. 실제 팀 DB 이관과 서버 배포는 확인 전이다. [테이블 정의 확인](#기동-확인)

  ```sql
  SELECT COUNT(*) AS missing_receipts
  FROM svc_notification.notification AS n
  LEFT JOIN svc_notification.notification_event_receipt AS r
    ON r.recipient_uuid = n.recipient_uuid AND r.event_id = n.event_id
  WHERE r.event_id IS NULL;
  ```

- Eureka에 `GET /eureka/apps/NOTIFICATION-SERVICE`를 `Accept: application/json`으로 요청한다. 응답의 `application.instance`에서 이번에 배포한 인스턴스를 찾아 `status`가 `UP`인지 확인하고, 해당 인스턴스의 `hostName`과 `port.$` 값을 기록한다.
- Gateway와 같은 Docker 네트워크에서 위 응답의 두 값을 사용해 `GET http://<hostName>:<port>/api/notifications/unread-count`를 인증 헤더 없이 호출한다. 실제 호출 주소와 HTTP 상태를 기록한다. 기대 결과는 `401 Unauthorized`이며, 이름 해석이나 연결에 실패하면 등록 주소를 통한 검증은 실패다.

## Kafka 댓글 및 팔로우 소비 기동

`NOTIFICATION_KAFKA_ENABLED=true`로 댓글과 팔로우 소비를 함께 켠다. 각 좋아요 구독은 아래 구독별 플래그가 필요하다. 리스너는 자동 토픽 생성을 사용하지 않는다. 아래 준비 절차는 격리 환경에만 적용한다.

1. 격리 로컬 Kafka 3.9.1과 MySQL 8.4.13을 준비한다. 브로커에 원본 토픽과 `<원본 토픽>.dlt`를 명시적으로 생성한다. 소비자가 원본과 같은 파티션 번호에 실패 메시지를 쓰므로 DLT는 원본과 파티션 수를 맞춘다. 로컬 단일 브로커에서는 복제 계수 1을 사용한다. 앱에는 원본 토픽의 읽기, 소비 그룹 사용, DLT 쓰기 권한이 필요하다.
2. [로컬 기동](#로컬-기동)의 DB 설정과 함께 아래 변수를 `bootRun` 전에 지정한다. 아래 예시는 격리 브로커에서 기본 토픽과 그룹을 사용한다.

   ```powershell
   $env:NOTIFICATION_KAFKA_ENABLED = 'true'
   $env:SPRING_KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:9092'
   ```

   댓글은 `notification.kafka.comment-topic`과 `notification.kafka.comment-group-id`로 각각 `comment.post-comment.v2`, `notification-comment-created-v2`를 사용한다. 댓글 DLT는 `comment.post-comment.v2.dlt`다. 기존 `NOTIFICATION_KAFKA_TOPIC`과 `NOTIFICATION_KAFKA_GROUP_ID`는 더 이상 읽지 않는다. 팔로우는 `notification.kafka.follow-topic`과 `notification.kafka.follow-group-id`로 각각 `member.follow.v1`, `notification-member-follow-v1`을 사용한다. 격리 브로커에도 `member.follow.v1`과 `member.follow.v1.dlt`가 필요하다. 유효한 커밋 오프셋이 없으면 `earliest`로 브로커에 남은 과거 이벤트부터 읽고, 재기동 시에는 커밋한 위치에서 이어간다.

3. [댓글 이벤트 예시](docs/notification.md#kafka-댓글-등록-이벤트)의 키와 본문을 테스트 생산자로 발행한다. 같은 키·본문을 다시 발행한 뒤 소비 그룹이 두 번째 레코드까지 커밋했는지 확인한다. MySQL `notification`에서 `recipient_uuid`와 `event_id`가 일치하는 행 한 건과 기존 알림 UUID를 확인한다. 아래 통합 테스트는 이 절차와 실패 처리를 자동으로 확인한다. [Kafka·MySQL 통합 테스트](#kafka와-mysql-통합-테스트)

4. [팔로우 계약](docs/notification.md#팔로우-알림-생성)에 따라 격리된 멤버 서비스에서 팔로우 → 취소 → 재팔로우를 실행한다. 원본 키와 이벤트 ID, 소비 오프셋, 수신자의 미읽음 수와 커밋 후 SSE를 대조한다. 취소에서는 알림이 늘지 않고 재팔로우에서 한 건이 추가된다.

5. 좋아요 소비를 검증하려면 격리 브로커에 [좋아요 원본과 DLT](docs/notification.md#kafka-좋아요-확정-이벤트)를 준비한다. 전역 플래그와 함께 검증에 필요한 구독 플래그를 `bootRun` 전에 설정한다.

   ```powershell
   $env:NOTIFICATION_KAFKA_POST_LIKE_ENABLED = 'true'
   $env:NOTIFICATION_KAFKA_COMMENT_LIKE_ENABLED = 'true'
   ```

   격리 게시판·댓글 서비스에서 게시글 즉시·배치, 댓글, 대댓글에 각각 좋아요를 요청한다. 작성자의 미읽음 알림 한 건과 커밋 후 SSE 한 번을 확인한다. 같은 이벤트의 키와 본문을 재전달한 뒤 소비 오프셋과 DB를 확인한다. 알림 수와 SSE는 증가하지 않아야 한다.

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

`NOTIFICATION_TEST_JDBC_URL`을 지정하면 테스트가 전용 DB에 테스트용 SQL을 적용하고, 루프백 HTTP 서버에 테스트 키로 서명한 JWT를 보낸다. 서비스의 내부 신원 검증을 거쳐 두 계정 격리, 유효하지 않은 신원에 대한 401, 페이지 경계, 동일한 404, 최초 읽음 시각, 동시 읽음·신규 커밋·롤백을 HTTP와 DB에서 확인한다. 정리 테스트는 24시간 경계, 미읽음 보존, 겹치는 정리 실행과 배치 실패 후 재시도를 확인한다.

팔로우 시나리오만 실행하려면 위 `try` 블록의 명령을 `.\gradlew.bat test --rerun-tasks --tests "*InboxHttpIntegrationTest.*Follow*"`로 바꾼다. 내부 유스케이스를 호출해 최초 저장과 재팔로우, 자기 팔로우 제외, 중복 시 UUID와 읽음 시각 보존, 정리 후 재생성 방지, 저장 실패 시 롤백과 수신자별 SSE 전송 시점을 확인한다.

`NOTIFICATION_TEST_JDBC_URL`을 지정하지 않으면 DB·HTTP 통합 테스트를 건너뛴다.

기존 알림의 키 이관을 검증하려면 `NOTIFICATION_TEST_MIGRATION_JDBC_URL`에 루프백의 빈 `notification_test_retention_upgrade` 스키마를 지정한다. 알림함 통합 테스트와 같은 계정에 이 스키마의 `DROP` 권한도 부여한다. 이관 테스트에서 전용 테스트 테이블 생성·이관·정리를 수행한다. 두 JDBC URL 중 하나라도 빠지면 이관 테스트를 건너뛴다.

팀 스키마 기동 검증에는 별도의 루프백 `svc_notification`을 두 개 준비한다. `NOTIFICATION_TEST_TEAM_SCHEMA_URL`은 최신 팀 스키마를 적용한 DB, `NOTIFICATION_TEST_TEAM_SCHEMA_INCOMPLETE_URL`은 변경 SQL을 적용하기 전 DB를 가리킨다. 두 환경의 `NOTIFICATION_TEST_DB_USER`·`NOTIFICATION_TEST_DB_PASSWORD`는 읽기 전용 계정을 지정한다. 각 URL의 테스트는 해당 변수를 지정했을 때 실행한다.

## Kafka와 MySQL 통합 테스트

[알림함 통합 테스트](#알림함-통합-테스트)의 `NOTIFICATION_TEST_JDBC_URL`, `NOTIFICATION_TEST_DB_USER`, `NOTIFICATION_TEST_DB_PASSWORD`를 설정한다. DB 잠금 대기를 확인하므로 테스트 계정에는 `performance_schema.data_lock_waits`와 `performance_schema.data_locks`의 `SELECT` 권한도 필요하다. 격리 브로커는 `127.0.0.1:<포트>`에서 연결할 수 있어야 한다. 테스트는 실행별 원본 토픽·DLT·소비 그룹을 사용하고, 토픽 생성·설정 변경·삭제와 그룹·테스트 행 정리를 수행한다.

```powershell
$env:NOTIFICATION_TEST_KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:9092'
try {
    .\gradlew.bat --no-daemon test --rerun-tasks --tests '*CommentKafkaMysqlIntegrationTest' --tests '*FollowKafkaMysqlIntegrationTest' --tests '*PostLikeKafkaMysqlIntegrationTest' --tests '*CommentLikeKafkaMysqlIntegrationTest'
} finally {
    Remove-Item Env:NOTIFICATION_TEST_KAFKA_BOOTSTRAP_SERVERS -ErrorAction SilentlyContinue
    Remove-Item Env:NOTIFICATION_TEST_DB_PASSWORD -ErrorAction SilentlyContinue
}
```

격리 테스트는 테스트 생산자로 발행한다. 실제 멤버 서비스 발행은 위 기동 절차에서 별도로 확인한다. 팔로우 테스트는 최초 구독 전 이벤트 처리, 재기동 후 오프셋 유지, 중복·언팔로우 제외, 재팔로우 생성과 키 불일치 시 저장 없이 DLT로 보내는 동작을 검사한다.

댓글 테스트는 중첩 답글의 직계 부모 수신과 소비 오프셋을 확인하고, 처음에 미읽음 알림이 저장되며 같은 이벤트를 다시 보내도 알림 UUID와 기존 읽음 시각이 유지되는지 확인한다. 읽은 알림 정리 후 같은 이벤트가 들어오면 오프셋이 진행되는 동안 새 알림과 SSE 변경 신호가 생기지 않는지도 확인한다. 자기 댓글, 잘못된 이벤트의 DLT, 일시적 DB 오류의 재시도, DLT 재처리, DLT 발행 실패 시 원본 오프셋 유지도 검사한다. Kafka 테스트 변수 없이 실행하면 이 통합 테스트는 건너뛴다.

## 개발 문서

- [작업 규칙](AGENTS.md)
- [개발 워크플로우](docs/WORKFLOW.md)
- [NTF-01 알림 정책과 ERD](docs/notification.md)

공통 계약은 팀 문서 `dev@42d8fb94`를 기준으로 한다. [PRD](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/prd.md#68-알림--ntf) · [알림 API](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/notifications.md) · [백엔드 컨벤션](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/convension/BACKEND_CODE_CONVENTIONS.md)
