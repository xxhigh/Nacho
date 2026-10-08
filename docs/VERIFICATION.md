# 검증 기록

## 2026-09-21

- `mvn test`: 11건 중 PostgreSQL 조건부 1건 제외, 10건 통과.
- `docker compose config --quiet`: 통과.
- 프런트엔드 Docker 이미지 빌드: Vue TypeScript 검사와 Vite 프로덕션 빌드 통과.
- Cloud Run 환경값(`PORT=8080`, 백엔드 `localhost:8081`)으로 `nginx -t`: 통과.
- 백엔드 Docker 이미지 빌드: Cloud SQL Connector, Spring Session JDBC, GCS SDK를 포함한 JAR 패키징 통과.
- Cloud Run 템플릿 환경변수 치환 후 YAML 구조 검사 및 배포 셸 문법 검사: 통과.
- 데이터 이전 스크립트 Bash 문법, Compose 설정, 민감 스냅샷·환경 파일 Git 제외 규칙: 통과.
- 2026-09-21 기준 실제 Artifact Registry 게시와 Cloud Run 배포는 미실행.
- 실제 DB 덤프·Cloud SQL import·GCS 동기화는 서비스 중단 시점과 대상 DB의 빈 상태·권한 검증이 남아 미실행(2026-09-22에 대상 DB 빈 상태·권한은 후속 확인).

## 2026-10-08 풀이 Tip 배포

- Cloud Build `c4fc772f-5e7f-432e-ae2d-457ab73c1b3b` 성공(2분 32초), 태그 `tips-20261008005355`의 프런트엔드·백엔드 이미지 게시. 소스 업로드 사전 검사 통과.
- `deploy.sh`로 Cloud Run 리비전 `nacho-00019-td7` 배포, 트래픽 100%, Ready. 리비전의 프런트엔드 이미지 다이제스트가 새 태그와 일치함을 Artifact Registry에서 확인.
- `https://nacho-test.online`에서 홈 200, `/tips/verbal-comprehension` 200, 인증 설정 API 200. 제공되는 TipsView 청크에 과목 5개 문서 제목이 모두 포함됨을 확인. 실제 브라우저 로그인 후 화면 확인은 미실행.
- 150명 유입·동시 50~60명 대비: 최근 30일 실측(요청 2.6만 건, 콜드 스타트 18~23초, p95 0.6초 미만, DB CPU 1% 미만)으로 비용은 7일 약 $20, 용량은 충분하다고 판단. 같은 이미지 태그로 최소 인스턴스 2·최대 10·기동 CPU 부스트를 적용한 리비전 `nacho-00020-mxg` 배포, Ready·트래픽 100%. 인증 설정 API 3회 200(0.07~0.24초), 풀이 Tip 페이지 200. 첫 배포 시도는 템플릿 변수 미치환으로 거부되어 서비스 변경 없이 실패했고 수정 후 재배포함. 가격 조회를 위해 Cloud Billing API를 프로젝트에 활성화함(과금 없음).
- Cloud Build `e4afc5cc-1bb0-480b-9456-fb5dfc942c6e` 성공(2분 22초), 태그 `release-20261008014440`로 리비전 `nacho-00021-qp2` 배포(최소 2·최대 10·기동 부스트 유지). 리비전 프런트엔드 다이제스트가 새 태그와 일치하고, 제공 CSS에서 작은 화면 메뉴 그룹 구분선 규칙이 사라졌음을 확인. 홈·풀이 Tip·인증 설정 API 200.

## 2026-09-22 GCP 사전 점검

- `deploy/gcp/env.local`의 필수 변수와 프로젝트·리전·리소스 이름 형식 확인. 파일은 Git에서 제외됨. `IMAGE_TAG`는 빌드 때 지정하고 `APP_BASE_URL`은 첫 배포 후 결정.
- 프로젝트 ACTIVE 및 결제 연결 확인. Cloud Build API 활성화, 서울 리전에 Docker 형식 Artifact Registry 저장소 생성 후 재확인.
- Cloud SQL 인스턴스는 PostgreSQL 18/RUNNABLE이며 대상 DB와 사용자가 존재함. 로컬 PostgreSQL 17 덤프의 실제 복원은 미검증.
- 이미지·이전용 버킷은 서울 리전에 있고 균일 버킷 권한과 공개 액세스 방지가 켜져 있음. 세 Secret의 활성 버전과 런타임 계정의 Secret 접근, Cloud SQL Client 권한, 이전용 버킷의 Cloud SQL 서비스 계정 읽기 권한 확인. Secret 값은 조회하지 않음.
- 런타임 계정의 Storage Object User 권한을 프로젝트 전체에서 이미지 버킷으로 축소하고, Cloud SQL Client 프로젝트 역할이 유지됨을 재확인.
- Cloud Build 기본 실행 계정은 Compute Engine 기본 계정이며 프로젝트 Editor 역할을 보유함. 실제 빌드에는 이 계정을 사용하지 않고 전용 계정을 지정함.
- Cloud Build 소스 업로드 목록에서 `deploy/gcp/env.local`이 포함되는 문제를 발견해 `.gcloudignore`를 수정. 수정 후 원본 문항·로컬 설정·이전 스냅샷이 제외되고 필요한 빌드 파일은 포함됨을 확인.
- 전용 빌드 계정에 Artifact Registry 저장소 Writer, 프로젝트 Logging Log Writer, 비공개 소스 버킷 Object Viewer만 부여. 소스 버킷은 서울 리전, 공개 방지·균일 권한·7일 삭제 정책 확인.
- Cloud Build 원격 빌드 `4afb99d6-7da4-47e4-9ffb-901084a7c95e` 성공. 태그 `prep-20260922010858`의 프런트엔드·백엔드 이미지 다이제스트 및 전용 서비스 계정 사용 확인. Cloud Run 배포와 데이터 이전은 미실행.
- 로컬 ADC 로그인 후 Cloud SQL Auth Proxy와 읽기 전용 SQL로 대상 DB를 확인: `public` 관계 0개, 가져오기 사용자 `CREATE` 권한 있음. 로컬 DB는 시험 11건·문항 1,100건·이미지 1,211건·응시 29건·사용자 1건이며 이미지 파일 1,211개. 이전용·이미지 버킷은 비어 있음.
- 사용자 승인에 따라 자동 백업 7회·PITR 로그 7일을 적용하려 했으나 Cloud SQL API가 Free Trial 인스턴스에서는 해당 설정을 허용하지 않아 HTTP 400을 반환. 재조회 결과 두 기능 모두 꺼져 있음. 유료 전환은 미실행, 실제 데이터 이전·Cloud Run 배포도 미실행.
- 사용자 결정: Cloud SQL은 Free Trial로 유지하고 유료 전환하지 않음. 기존 데이터 이전은 Free Trial의 백업·PITR 부재를 고려한 별도 결정 전까지 보류.
- Cloud Run `nacho`를 공개 Invoker 권한 없이 배포. 최초 `PORT` 예약 환경변수 중복으로 거부되어 템플릿에서 제거한 뒤 두 리비전 배포 완료. 최신 리비전 Ready, IAM 정책에 `allUsers` 바인딩 없음. 익명 홈 403, ID 토큰을 사용한 홈 200·`/api/auth/configuration` 200·`/api/exams` 200(`[]`) 확인.
- 배포 시 Flyway가 대상 DB에 `public` 관계 9개를 생성. 기존 데이터는 이전하지 않았지만 대상 DB는 이제 비어 있지 않으므로 기존 단발 가져오기를 바로 실행할 수 없음. 가져오기 스크립트에 빈 DB 사전 검사 추가; 새 빈 DB 또는 명시적 정리 계획 필요.
- Google 로그인 활성화 환경의 시험 목록·응시·결과·이미지 API에 서버 측 세션 인증을 적용. MockMvc에서 미인증 401과 로그인 세션의 목록 200 확인. `mvn test` 전체 통과(샌드박스 밖 JVM 에이전트 환경); PostgreSQL 조건부 통합 테스트는 DB 환경변수 미지정으로 제외.
- Cloud Build `e0ce50a9-d25d-4338-a38f-f8073dd46d49` 성공, 이미지 태그 `auth-202609221110` 배포. Cloud Run 최신 리비전 `nacho-00003-qb8` Ready. ID 토큰으로 Cloud Run 인증 후 앱 세션 없이 `/api/auth/configuration` 200, `/api/exams`·응시 결과·이미지 401 확인. Cloud Run 익명 요청 403, `allUsers` Invoker 바인딩 없음. Google OAuth 실제 브라우저 로그인은 미검증.
- Google 로그인 활성화 시 브라우저 변경 API의 CSRF 검사를 적용하고 세션 토큰 발급 엔드포인트를 추가. 로그인 후 토큰 없는 시험 시작 403, 발급받은 토큰을 보낸 시험 시작 201·로그아웃 204를 MockMvc로 확인. 백엔드 전체 테스트, 프런트엔드 빌드, Playwright 모의 API 9건 통과·실제 API 조건부 2건 제외. 최종 제출 요청의 CSRF 헤더도 확인. 사용자가 Google OAuth 리디렉션 URI 등록 완료를 알렸으나 실제 브라우저 왕복은 비공개 Cloud Run 상태라 미검증.
- Cloud Build `7ec8d992-4096-4c37-8200-15769a5945fe` 성공, 태그 `csrf-202609221125`의 비공개 Cloud Run 리비전 `nacho-00004-wwg` Ready. Cloud Run ID 토큰으로 접근한 앱에서 설정 API 200, 세션 없는 CSRF 발급·시험 목록 401, CSRF 없는 시험 시작 403. Cloud Run 익명 요청 403 및 `allUsers` Invoker 바인딩 없음. OAuth 시작 응답의 `redirect_uri`가 등록된 `https://nacho-tjyx5wi2nq-du.a.run.app/login/oauth2/code/google`과 일치함을 확인. 실제 브라우저 로그인 왕복은 미검증.
- Flyway V5가 응시 기록에 nullable 사용자 FK와 인덱스를 추가. 새 응시에는 로그인 사용자 ID를 저장하고, 모든 응시 API에서 사용자 ID와 기존 비밀 토큰을 함께 검사. 소유자 없는 기존 행은 유지하되 Google 로그인 환경에서 접근 불가. 프런트엔드 응시기록은 현재 계정 ID로 필터링. 백엔드 기본 테스트, 프런트엔드 빌드, Playwright 9건 통과(실제 API 조건부 2건 제외).
- 기존 데이터와 분리된 일회용 PostgreSQL 17 컨테이너에서 Flyway V1–V5 적용과 응시 전체 통합 테스트 통과. 다른 사용자 ID·소유자 없는 로컬 모드가 소유자 있는 응시에 접근하지 못함을 확인. 일회용 컨테이너는 종료 후 자동 제거. 기존 기록의 계정 연결 방식은 미결.
- Cloud Build `95b730eb-006a-47c0-8a0f-1e2da0d0d9b9` 성공, 태그 `owner-202609221444`를 비공개 Cloud Run 리비전 `nacho-00005-sz4`에 배포. Cloud SQL 읽기 전용 조회로 Flyway 버전 5와 응시·사용자 0건 확인. 앱 세션 없는 시험 목록·결과 401, Cloud Run 익명 요청 403, `allUsers` 바인딩 없음. 기존 데이터 이전·공개 접근은 미실행.
- 사용자 승인에 따라 Cloud Run `nacho`의 Invoker IAM 검사를 비활성화해 공개. 리비전 `nacho-00005-sz4`와 프런트엔드·백엔드 이미지 `owner-202609221444`는 그대로이며 서비스 Ready. 익명 홈과 인증 설정 API 200, 시험 목록·응시 결과 401, Google OAuth 시작 302 및 등록된 리디렉션 URI 일치 확인. 관리자 API는 잘못된 토큰 헤더에 503으로 비활성화 확인. 실제 Google 계정 로그인 왕복은 브라우저 사용자 확인 대기. Free Trial 설정·기존 데이터 이전은 변경하지 않음.
- 사용자가 실제 브라우저 Google 로그인 성공을 확인. Cloud SQL Auth Proxy를 통한 읽기 전용 집계에서 사용자 1건·시험 0건·응시 0건, 사용자 `last_login_at` 갱신 확인(개인정보 값은 조회하지 않음). 기존 단발 가져오기 스크립트의 빈 DB 전제가 현재 상태와 맞지 않으므로 데이터 이전은 계속 보류.
- Cloud Run 오류 로그의 Conscrypt 네이티브 라이브러리 로드 실패는 Alpine 런타임에서 발생했지만, 로그에 JDK TLS 대체와 정상 서버 시작·OAuth 응답이 이어짐. 현재 기능 장애 증거는 없으며 런타임 이미지 교체 여부는 후속 검토.
- 사용자 승인에 따라 로컬 사용자·응시 기록을 제외한 콘텐츠 전용 절차 작성 및 실행. 로컬 프런트엔드·백엔드를 잠시 중단하고 PostgreSQL 17에서 `exams`, `media`, `questions`만 custom-format 덤프. 이미지 1,211개에 대해 DB 키·파일명·SHA-256 일치를 검증하고 로컬 서비스 재시작. 로컬 사용자 1건·응시 29건은 스냅샷에서 제외하고 원본은 삭제하지 않음.
- 비공개 GCS 버킷에 이미지 1,211개를 `--no-clobber`로 업로드. 최초 원격 목록 검증은 `gcloud storage ls --recursive`의 디렉터리 헤더를 객체로 오인해 중단됐으며 DB 복원은 시작되지 않았음. 검증기를 수정해 원격 객체 이름 전수 일치 확인 후 재실행. 처음·마지막 객체를 다시 읽어 SHA-256 일치 확인.
- Cloud SQL Flyway V5의 빈 콘텐츠 테이블에 3개 테이블 데이터만 `pg_restore --single-transaction`으로 복원. 읽기 전용 사후 조회: 시험 11개, 문항 1,100개(전부 `ready`), 이미지 메타데이터 1,211개, 클라우드 사용자 1개, 응시 0개, 100문항 규칙 위반 시험 0개. 익명 홈 200·시험 API 401·인증 설정 200. 로그인 브라우저의 시험 목록·이미지 화면은 사용자 확인 대기. Free Trial 설정은 변경하지 않음.
- 사용자가 로그인 브라우저에서 문제·이미지 표시를 확인. 이후 Cloud Run 요청 로그 집계(06:20 UTC 이후): 시험 조회 200 2건, 이미지 조회 200 8건, 시험 시작 201 1건, 응시 조회 200 7건, 응시 POST 200 1건·204 4건. Cloud SQL 읽기 전용 조회에서 사용자 1건·응시 1건(제출 완료)·응시 문항 100건 확인. 요청 로그에 5xx 없음.
- Free Trial의 자동 백업 부재에 대응해 Cloud SQL 전체 DB를 비공개 서울 버킷 `gs://nacho-migration-temp/manual-db-export/20260922T063922Z/nacho.sql.gz`로 표준 SQL 내보내기. 서버리스 오프로드·유료 전환은 사용하지 않음. 객체 841,825바이트, gzip 검사 통과. 덤프의 주요 행 수: 시험 11·문항 1,100·이미지 1,211·사용자 1·응시 1·응시 문항 100; 세션 0. 버킷 공개 멤버 없음·공개 접근 방지·균일 권한 확인. Cloud SQL 계정의 임시 Object Creator 권한은 내보내기 후 회수해 기존 Object Viewer만 유지. 실제 복원 시험과 정기 내보내기·보존 정책은 미결.

## 2026-09-17

### 완료

- 기존 `AGENTS.md`는 작업 시작 시 0바이트 파일로 존재함을 확인했습니다. 수정하지 않았습니다.
- `docker compose config --quiet`: 통과.
- `frontend/package.json`, `frontend/tsconfig.json`, Hallmark 설정 JSON 구문 검사: 통과.
- `xmllint --noout backend/pom.xml`: 통과.
- 원본 전수 JSON 검사: 11회차, 1,100문항. 모두 완료 플래그와 정답·보기가 존재합니다.
- 로컬 이미지 참조 재검수: 33개 누락 참조는 모두 해설의 Windows 임시 GIF이며, 영향 문항 29개에는 같은 풀이가 텍스트·TeX로 존재합니다.
- 역할별 이미지 검사 스크립트: 영향 29문항 = 텍스트형 15 + 정상 문제 이미지형 14, 필수 이미지 누락 0. 통과.
- `npm run build`: TypeScript 검사 및 Vite 프로덕션 빌드 통과.
- `npm run test:e2e`: 목 API 기반 Playwright 3건 통과, 실제 API 조건부 2건 제외.
- 반응형 시험 화면: 320/375/414/768/1440px에서 가로 넘침 없음 확인.
- `mvn test`: 7건 중 PostgreSQL 조건부 1건 제외, 6건 통과.
- PostgreSQL 통합 실행: 7건 전체 통과, Flyway V1/V2 적용 확인.
- `docker compose config --quiet`: 통과.
- 백엔드·프런트엔드 Docker 이미지 빌드 및 Compose 재기동 완료.

| 회차 | 해설 임시 GIF 참조가 있는 문항 |
| --- | --- |
| `2025_하_1` | 50, 57, 81, 84, 88, 89, 90 |
| `2025_하_2` | 44, 50, 60, 83, 85, 87, 89, 91 |
| `2025_하_3` | 49, 51, 54, 84, 90, 91, 92 |
| `2026_상_1` | 42, 48 |
| `2026_상_2` | 47, 51, 52, 58, 60 |

29문항 중 15개는 이미지가 필요 없는 텍스트형 문제입니다. 나머지 14개는 수열을 표시하는 문제용 `1.jpg`가 모두 존재하며 스크린샷과 대조했습니다. 누락된 GIF는 해설 중간의 편집기 잔여 요소이고, 이를 제외해도 식·계산 과정·정답 문장이 남습니다. 따라서 이 29문항은 이미지 누락으로 출제 제외하지 않습니다. 질문·지문·보기의 필수 이미지가 실제로 누락된 경우에만 검수 대상으로 분류합니다.

### 생략한 추가 검증

- 영역 시간을 15분으로 수정한 뒤 JUnit 테스트와 Docker 재빌드는 통과했습니다.
- 사용자 요청에 따라 Playwright 재실행과 실행 중 API·가져오기 결과의 추가 점검은 생략했습니다.

### 준비된 테스트

- `LocalMediaStorageTest`: 경로 이탈 차단, 내용 기반 객체 보존, 파일 형식 거부.
- `GcsMediaStorageTest`: 객체 접두사, 생성 전용 업로드, 중복 객체 처리, 키 검증, 저장소 오류 구분.
- `ContentNormalizerTest`: 스크립트 제거, 필수 이미지 누락 검수, 해설 임시 GIF 무시, 잘못된 정답 검수, MathML 보존.
- `ExamFlowIntegrationTest`: 재가져오기 중복 방지, 토큰 검사, 정답 비공개, 자동 저장/재조회, 응시 스냅샷, 중복 제출, 제출 후 수정 거부, 시간 종료.
- `frontend/tests/practice.spec.ts`: 목록/검색/빈 상태/실패 상태, 모바일 넘침, 저장 실패 복구, 실제 응시 흐름, 이미지 업로드·조회·중복 제거.
- `frontend/tests/tips.spec.ts`: 사이드바 풀이 Tip 그룹의 과목 링크 순서, 과목별 페이지 전환, 과목당 문서 하나 표시, 잘못된 주소의 첫 과목 이동, 작은 화면 햄버거 메뉴 열기·선택 후 닫힘·Escape·바깥 클릭.

실행 명령과 필요한 환경변수는 [README](../README.md)의 검증 절을 참고하세요.
