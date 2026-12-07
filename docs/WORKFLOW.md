# 알림 서비스 개발 워크플로우

이 워크플로우는 `KJM-notification-service`에서 사용하는 개발 순서와 검증 방법을 기록한다. 팀 공통 절차는 공통 문서 `dev@42d8fb94`를 따른다. [공통 워크플로우](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/ai/WORKFLOW.md) · [백엔드 컨벤션](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/convension/BACKEND_CODE_CONVENTIONS.md)

## 개발 순서

첫째 PR과 둘째 PR은 문서 정리와 로컬 기동으로 정한다. 이후에는 함께 리뷰하고 검증할 수 있는 작업을 사용자 흐름별로 묶는다. 알림함과 실제 인증 연동을 어디까지 함께 검증할지는 의존 서비스 준비 상태로 결정한다.

| 작업 묶음 | 선행 조건 | 변경 범위와 완료 증거 |
| --- | --- | --- |
| 1. 문서 정리 | 서비스 저장소와 공통 기준 커밋 확인 | README, AGENTS, 워크플로우, 정책·ERD를 정리한다. 문서 링크, 공통 계약, 원본 제약, 미정 결정을 대조한다. |
| 2. 로컬 기동 | 빌드 버전·프로필·공용 DB 스키마 확인 | Java·Gradle Wrapper·Spring, MySQL, 개발용 Swagger를 설정한다. 격리 MySQL에 공용 스키마 SQL을 적용한 뒤 서비스 기동과 Swagger를 확인한다. 팀의 실행·배포 경로에 필요한 Docker 범위와 운영 프로필의 문서 노출도 확인한다. |
| 3. 본인 알림함 | 기동·DB, 인증 주체 계약, 백엔드·프론트엔드 분담 합의 | 목록·미읽음 수·개별 읽음·모두 읽음을 구현한다. 두 계정의 격리, 최초 읽음 시각, 모두 읽음 경합과 새 알림을 MySQL·HTTP에서 확인한다. |
| 4. 실제 인증과 라우팅 | 연동 대상 Auth·Eureka·Gateway 버전과 인증·라우트 계약 확인 | 실제 로그인 후 Eureka에 등록된 `notification-service`를 Gateway로 호출한다. 외부 `/notification-service/api/**`가 서비스의 `/api/**`로 전달되는지, 인증 및 실패 응답이 정책과 일치하는지 검증한다. |
| 5. Kafka 알림 생성 | 생산자·토픽·이벤트 버전과 ID·테스트 브로커 확인 | 올바른 수신자에게 알림 한 건이 생기고 같은 이벤트 재수신 시 한 건이 유지되는지 확인한다. 소비 실패, 오프셋 커밋, 재시도·DLQ는 실제 브로커·생산자 계약에 따라 결정한다. |
| 6. SSE와 운영 | 읽음·생성 흐름, 연결 유지 및 배포 제한 확인 | SSE 재연결 뒤 알림 목록과 수를 재조회한다. 읽은 알림 보관의 날짜 경계와 outbox 재시도·수동 재처리를 검증한다. |

로컬 기동 계획에서 JDK·Gradle·Spring 버전과 환경 변수, 포트, DB 준비·기동 명령을 확정하고 README에 기록한다. 실제 인증 연동을 시작할 때는 Auth 로그인 경로·JWKS와 Gateway 인증 방식·알림 라우트·내부 토큰 계약을 대상 커밋에서 대조한다. 필요한 Auth 또는 Gateway 변경은 각 소유 저장소의 작업으로 연결한다. [공통 Gateway 계약](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/api/README.md#서비스-id와-gateway-매칭) · [알림 정책과 ERD](notification.md)

## 백엔드·프론트엔드 분담

문서 정리 PR을 마친 뒤 로컬 기동 PR을 진행하는 동안 분담을 논의한다. 첫 기능인 본인 알림함의 실행 계획을 승인하기 전에 양쪽의 구현 범위와 통합 검증 기준을 확정한다.

| 담당 | 합의할 범위 |
| --- | --- |
| 백엔드 | 로그인한 본인의 목록·미읽음 수·개별 및 모두 읽음 API를 구현한다. 접근 권한, 최초 읽음 시각, 실제 미읽음 수를 서버에서 관리한다. |
| 프론트엔드 | 헤더의 미읽음 배지와 알림 목록을 표시한다. 로딩·빈 목록·오류 상태와 읽음 요청 후 목록·배지 갱신을 처리한다. |
| 공동 | 화면 행동을 API에 연결하고 성공·실패 시 화면 전환과 통합 검증 기준을 합의한다. 양쪽 저장소에서 같은 사용자 흐름을 검증한다. |

첫 기능 계획서에 `화면 행동 → 호출 API → 화면 갱신 → 검증 기준` 표를 둔다. 예를 들어 미읽음 알림을 선택하면 개별 읽음 API 성공 뒤 목록의 읽음 표시와 배지 수가 함께 갱신되는지 확인한다. SSE 구독과 재연결의 분담은 실시간 단계의 계획에서 정한다.

## 승인과 Git 절차

1. 메인은 문서와 저장소 상태를 조사하고 사용자가 검토할 계획에 변경 범위·선행 조건·완료 기준을 기록한다.
2. 계획 승인 후 알림 저장소에 이슈를 작성한다. 사용자의 이슈 승인을 확인한 뒤 `dev`에서 `타입/이슈번호-작업명` 브랜치를 만든다. 첫 문서 작업은 [이슈 #1](https://github.com/louie-kury/KJM-notification-service/issues/1)의 `docs/1-notification-workflow`다.
3. 승인된 범위의 작성·검증을 진행한다. 코드나 외부 계약에 영향이 있으면 독립 코드 리뷰를 수행한다. 실제 화면 또는 외부 API 동작을 완료 기준으로 삼은 작업은 별도 QA를 수행한다. 수정 후에는 지적 사항의 해결 여부를 확인한다.
4. 검증 결과를 정리하고 승인 범위에서 커밋·푸시를 진행한다. 게시 승인 후 `dev` 대상 PR을 올린다. GitHub Approve와 최종 머지는 사람이 한다. [승인 절차](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/ai/HUMAN_GATES.md) · [Git 컨벤션](https://github.com/louie-kury/louie-kury-document/blob/42d8fb94c67118ed35310282eebbad84cef6539a/docs/convension/GIT_CONVENTIONS.md)

## 검증 결과 기록

| 범위 | 남길 증거 |
| --- | --- |
| 문서 | 문서 안팎 링크, 공통 기준 커밋과 제약 대조, 변경 파일 목록, `git diff --check` 및 스테이징 후 `git diff --cached --check` |
| 빌드·단위·회귀 | 명령, 검사한 사례, 통과·실패 결과 |
| MySQL·직접 HTTP | 적용한 공용 SQL의 버전, 앱의 스키마 검사 결과, 요청·응답, DB 기록과 읽음 상태 |
| 실제 연동 | Auth·Eureka·Gateway·Kafka·SSE 중 사용한 대상 버전, 재현 환경, 실제 요청이나 이벤트 처리 결과 |

PR에 완료 기준별 증거와 실행한 명령을 남긴다. 환경이나 의존 서비스가 준비되지 않아 실행하지 못한 검증은 사유와 범위를 알린다.

## 변경 소유권

서비스의 개발 순서·검증 방법은 이 문서에, 알림 정책·ERD 요약과 공통 계약 변경 후보는 [알림 정책과 ERD](notification.md#공통-계약-변경-추적)에 기록한다. 팀 공통 PRD·API·ERD는 `louie-kury-document`에서 관리한다. 팀 합의를 거쳐 공통 계약 변경을 별도 PR로 반영하고 서비스 문서에 그 PR을 연결한다. [README로 돌아가기](../README.md)
