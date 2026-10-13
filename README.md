# Nacho · 인적성 연습실

Spring Boot + Vue 3(TypeScript) + PostgreSQL로 구성한 Nacho 인적성 모의고사 프로젝트입니다. 기존 `question_images/`의 `source.json`과 로컬 이미지를 가져와 영역별 시험 진행, 답안 저장, 제출·채점, 해설 복습을 제공합니다.

## Docker로 실행

Docker Desktop 또는 Docker Engine + Compose가 필요합니다. 저장소 루트에서 실행합니다.

```sh
cp .env.example .env
docker compose up --build -d
docker compose logs -f backend
```

브라우저에서 **http://localhost:8080**에 접속합니다. 최초 실행에는 의존성 다운로드, DB 생성, 문항·이미지 가져오기가 진행되므로 시간이 걸립니다. `Question import: Report[...]` 로그로 처리 결과를 확인할 수 있습니다.

### Google 로그인 설정

Google Cloud Console에서 **웹 애플리케이션** OAuth 클라이언트를 만들고 승인된 리디렉션 URI에 `http://localhost:8080/login/oauth2/code/google`을 등록합니다. `.env`에서 다음 값을 설정한 뒤 컨테이너를 다시 빌드하세요.

```dotenv
GOOGLE_AUTH_ENABLED=true
GOOGLE_CLIENT_ID=발급받은-client-id
GOOGLE_CLIENT_SECRET=발급받은-client-secret
GOOGLE_REDIRECT_URI=http://localhost:8080/login/oauth2/code/google
APP_FRONTEND_URL=http://localhost:8080
```

```sh
docker compose up --build -d
```

프런트엔드와 백엔드를 직접 실행한다면 리디렉션 URI는 `http://localhost:8081/login/oauth2/code/google`, `APP_FRONTEND_URL`은 `http://localhost:5173`으로 설정합니다. Google에 등록한 URI와 애플리케이션 값은 문자 단위로 같아야 합니다. 최초 로그인은 `users` 테이블에 계정을 만들고, 이후 로그인은 이름·이메일·프로필 이미지를 갱신합니다.

- `frontend`: Vue 정적 파일과 `/api` 프록시를 제공하는 Nginx.
- `backend`: Spring Boot API. 외부에 직접 포트를 노출하지 않습니다.
- `postgres`: PostgreSQL 17. 로컬 개발용으로 `127.0.0.1:5432`에 연결합니다.
- `postgres_data`: DB 영속 볼륨.
- `media_data`: 업로드·가져온 이미지 영속 볼륨.
- `question_images/`: 백엔드에 읽기 전용 마운트합니다. 원본을 수정하지 않습니다.

```sh
docker compose ps
docker compose logs --tail=100 backend
docker compose down
```

`down`은 영속 볼륨을 보존합니다. `down -v`는 DB와 이미지 볼륨을 삭제하므로 초기화하려는 경우에만 사용하세요. 기본 포트가 사용 중이면 `.env`의 `WEB_PORT`, `POSTGRES_PORT`를 변경합니다.

## 문항 가져오기와 이미지 업로드

첫 실행과 백엔드 재시작 시 전체 데이터를 재검증합니다. 시험/문항은 원본 폴더명과 번호로 갱신되고 이미지는 내용 해시로 중복 저장을 피합니다. 한 회차는 하나의 DB 트랜잭션으로 처리되며 실패하면 해당 회차 변경 전체가 롤백됩니다.

`/admin`에서 `.env`의 `ADMIN_TOKEN`을 입력하면 수동 재가져오기, 검수 목록 조회, 미분류 문항의 유형 지정, 이미지 업로드가 가능합니다. 키는 브라우저 저장소에 보관하지 않습니다. 운영 환경의 키는 Secret Manager의 `nacho-admin-token`에서 주입합니다. 업로드는 JPEG/PNG/GIF/WebP, 파일당 10MB까지 지원합니다. 업로드 응답의 `/api/media/{id}` URL로 이미지를 확인할 수 있습니다. 문항에 새 이미지를 연결하는 편집 기능은 아직 없습니다.

가져오기 대상은 `<시험폴더>/<문항번호>/source.json`의 스키마 버전 2입니다. 원본 `problems.json`, `progress.json`, `screenshot.png`는 공개하지 않습니다. 질문·지문·보기의 필수 이미지 누락, 잘못된 정답, 수집 미완료 문항은 검수 대상으로 저장하고 출제에서 제외합니다. 해설 편집기에 남은 임시 GIF는 같은 풀이가 텍스트·TeX로 존재하면 제거하고 출제합니다. HTML은 허용 태그만 남기고 실제 문제 이미지는 로컬 미디어 ID로 변환합니다. 재검수 내역은 [이미지 누락 재검수](docs/CONTENT_REVIEW.md)에 있습니다.

## 로컬 개발

Java 21, Maven 3.9+, Node.js 22.12+, PostgreSQL 17을 사용합니다. 프런트엔드는 [Vue 공식 Vite/TypeScript 구성](https://vuejs.org/guide/quick-start)을 따르며, Java 호환 범위는 [Spring Boot 공식 문서](https://docs.spring.io/spring-boot/system-requirements.html)를 참고하세요.

DB만 컨테이너로 실행:

```sh
docker compose up -d postgres
```

별도 터미널에서 백엔드:

```sh
cd backend
ADMIN_TOKEN=local-development-admin-change-me IMPORT_ON_STARTUP=true mvn spring-boot:run
```

별도 터미널에서 프런트엔드:

```sh
cd frontend
npm install
npm run dev
```

http://localhost:5173 에 접속합니다. Vite는 `/api`를 `localhost:8081`로 전달합니다. Maven 실행은 루트 `.env`를 자동으로 읽지 않으므로 DB 비밀번호/포트를 바꿨다면 환경변수도 전달하세요.

최초 `npm install`에서 `package-lock.json`을 생성합니다. 이후에는 이 파일을 저장소에 보관하고 `npm ci`로 설치하세요. 현재 환경의 실제 검증 범위는 [검증 기록](docs/VERIFICATION.md)에 구분했습니다.

| 환경변수                                   | 기본값 / 역할                                                                                                    |
| ------------------------------------------ | ---------------------------------------------------------------------------------------------------------------- |
| `DATABASE_URL`                             | `jdbc:postgresql://localhost:5432/skct`                                                                          |
| `POSTGRES_USER`, `POSTGRES_PASSWORD`       | `skct`, `skct-local-dev`                                                                                         |
| `DB_MAX_POOL_SIZE`, `DB_MIN_IDLE`          | HikariCP 연결 수. 기본값 `5`, `0`                                                                                |
| `DB_CONNECTION_TIMEOUT_MS`                 | DB 연결 대기 제한. 기본값 `10000`ms                                                                              |
| `SESSION_TIMEOUT`                          | JDBC 로그인 세션 유효 시간. 기본값 `50h`                                                                         |
| `SESSION_COOKIE_SECURE`                    | HTTPS 운영 환경은 `true`, 로컬 HTTP는 `false`                                                                    |
| `QUESTION_SOURCE`                          | 백엔드 작업 디렉터리 기준 `../question_images`                                                                   |
| `MEDIA_ROOT`                               | 로컬 저장소 경로. 백엔드 작업 디렉터리 기준 `../.local/media`                                                    |
| `STORAGE_TYPE`                             | `local` 또는 Google Cloud Storage를 사용하는 `gcs`                                                              |
| `GOOGLE_CLOUD_PROJECT`                     | GCS 클라이언트 프로젝트. Cloud Run에서는 서비스 계정 환경에서 자동 확인 가능                                    |
| `GCS_BUCKET`, `GCS_OBJECT_PREFIX`          | 비공개 이미지 버킷과 객체 접두사. 접두사 기본값 `media`                                                         |
| `IMPORT_ON_STARTUP`                        | 로컬 `false`, Compose `true`                                                                                     |
| `ADMIN_TOKEN`                              | 로컬 기본 공백이면 관리자 API 비활성화                                                                           |
| `EXAM_DURATION_MINUTES`                    | 시험 목록에 저장하는 전체 기준 시간 `75`. 실제 진행은 영역별 15분을 서버에서 강제                                |
| `API_PROXY_TARGET`                         | Vite API 대상 `http://localhost:8081`                                                                            |
| `GOOGLE_AUTH_ENABLED`                      | Google 로그인 활성화 여부. 자격 증명 설정 후 `true`                                                              |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google Cloud Console의 웹 애플리케이션 OAuth 클라이언트 자격 증명                                                |
| `GOOGLE_REDIRECT_URI`                      | Google 승인된 리디렉션 URI와 정확히 일치해야 함. Compose 기본값 `http://localhost:8080/login/oauth2/code/google` |
| `APP_FRONTEND_URL`                         | 로그인 성공·실패 후 돌아갈 프론트엔드 주소                                                                       |

재가져오기는 기존 시험의 기준 시간도 갱신합니다. 시험은 5개 영역 × 15분으로 총 75분이며, 영역 간 남은 시간은 이월되지 않습니다. 회차별 문제 풀이에서 모의·연습 모드를 선택할 수 있습니다. 모의는 시험과 다음 영역이 자동으로 시작되며, 연습은 각 영역의 시작 버튼을 누른 뒤 15분 타이머가 흐릅니다. 연습의 대기 상태는 서버에 저장되어 새로고침하거나 오래 자리를 비워도 시간이 흐르지 않습니다.

## 구조와 API

```text
backend/                  Spring Boot, JDBC, Flyway, 테스트
frontend/                 Vue 화면, TypeScript, Vite, Playwright
question_images/          기존 문항 원본 (읽기 전용)
tokens.css                화면 색상·글꼴·간격 토큰
compose.yaml              앱·DB 컨테이너와 영속 볼륨
docs/                     구조 설명, 미결 사항, 검증 기록
capture_question_images.py 기존 수집 스크립트
```

| API                                                   | 역할                                                |
| ----------------------------------------------------- | --------------------------------------------------- |
| `GET /api/exams`                                      | 출제 가능 문항 수와 검수 문항 수를 포함한 시험 목록 |
| `GET /api/practice/catalog`                           | 과목·세부 유형별 출제 가능 문항 수 조회              |
| `POST /api/practice/attempts`                         | 과목 또는 유형에서 최대 100문항의 무제한 연습 생성   |
| `POST /api/exams/{id}/attempts`                       | `{ "mode": "EXAM" 또는 "EXAM_PRACTICE" }`로 응시 생성 (생략 시 모의)                 |
| `GET /api/attempts/{id}`                              | 현재 영역 문제·영역 마감 시각·전체 진행 상태 조회   |
| `GET /api/attempts/{id}/status`                       | 응시기록에서 서버의 제출 완료 여부와 점수 확인      |
| `POST /api/attempts/{id}/questions/{questionId}/start` | 문제 풀이 시간 측정 시작 (중복·새로고침 시 유지) |
| `POST /api/attempts/{id}/questions/{questionId}/complete` | 답안이 있는 문제의 풀이 시간 확정 (멱등) |
| `PUT /api/attempts/{id}/answers/{questionId}`         | `{ "selected": [1], "flagged": false }` 저장        |
| `POST /api/attempts/{id}/sections/{section}/start`    | 회차 연습의 현재 영역 시작 (중복 요청 시 시간 유지) |
| `POST /api/attempts/{id}/sections/{section}/complete` | 현재 영역 제출, 모의는 다음 영역 시작·연습은 대기               |
| `POST /api/attempts/{id}/submit`                      | 멱등 제출·채점                                      |
| `GET /api/attempts/{id}/result`                       | 제출 후 정답·해설 조회                              |
| `GET /api/media/{id}`                                 | 이미지 제공                                         |
| `POST /api/admin/imports`                             | 서버에 마운트된 원본 재가져오기                     |
| `GET /api/admin/issues`                               | 검수 목록                                           |
| `GET /api/admin/classifications/unclassified`         | 전체 과목의 미분류 문항과 유형 선택지 조회    |
| `PUT /api/admin/questions/{id}/classification`        | 문항 유형을 수동 분류로 저장                        |
| `POST /api/admin/media`                               | `multipart/form-data`의 `file` 이미지 업로드        |

문제 헤더에는 이전 최단 풀이 시간과 이번 풀이 시간(분:초)을 표시합니다. 문제를 표시할 때 서버에서 측정을 시작하고, 답안을 선택한 문제는 다음 문제로 이동하거나 영역·시험을 실제 제출할 때 시간을 확정합니다. 자동 시간 만료는 영역 마감 시각까지만 기록합니다. 새로고침으로 시작 시각이 초기화되지 않으며, 페이지를 닫거나 다른 탭으로 이동한 시간도 경과 시간에 포함됩니다. 정오답과 관계없이 같은 로그인 사용자의 동일한 원본 문항 기록을 모의·회차 연습·유형 연습 사이에서 비교하며, 현재 응시의 기록은 이전 최단 기록에 포함하지 않습니다. 미응답 문제와 기능 추가 전 기록에는 시간이 없어 ‘없음’으로 표시합니다. 결과 화면에도 문항별 풀이 시간을 표시합니다.

사이드바 ‘풀이 Tip’ 그룹은 `frontend/src/content/tips/<과목>_<순번>_<제목>.md`를 빌드 시점에 번들해 과목마다 한 페이지(`/tips/<과목 키>`)로 보여줍니다. 과목당 문서 하나를 원칙으로 하며, 같은 과목에 여러 파일이 있으면 순번 순서로 이어 붙입니다. 마크다운은 `marked`로 변환하고 DOMPurify로 정화하므로 이미지·링크·스크립트는 표시하지 않습니다. 문서를 추가하거나 고친 뒤에는 프런트엔드를 다시 빌드해야 반영되며, 모바일 화면에서도 응시기록과 함께 열 수 있습니다.

과목 분류는 문항 번호(1–20, 21–40, 41–60, 61–80, 81–100)를 기준으로 저장합니다. 유형은 [공식 분류표](docs/problems-classification.md)를 기준으로 운영 1,100문항을 전부 검토했으며, 문항별 결과와 사유는 [전체 분류 검토 기록](docs/classification-review.md)과 `classification/reviewed-questions.csv`에 보존합니다. 수열추리도 세 유형과 미분류 연습을 제공합니다. 검토한 유형과 판별할 수 없는 미분류는 `classification_source = 'MANUAL'`로 저장되어 재가져오기와 자동 분류에서 보존됩니다. 목록에 없는 새 문항은 보수적으로 자동 분류하고 확실하지 않으면 미분류로 남깁니다.

Google 로그인이 활성화되면 시험 목록·응시·결과·이미지 API는 로그인 세션을 요구하며, 미인증 조회에는 401을 반환합니다. 브라우저는 `GET /api/auth/csrf`로 세션의 CSRF 토큰을 받은 뒤 변경 요청에 `X-CSRF-TOKEN` 헤더를 붙입니다. 토큰이 없는 변경 요청은 403입니다. 새 응시 기록에는 로그인 사용자 ID를 저장하며, 조회·저장·제출·결과 조회에는 같은 사용자와 `X-Attempt-Token`을 모두 요구합니다. 관리자 API에는 별도로 `X-Admin-Token` 헤더가 필요합니다. 브라우저 응시기록 목록도 현재 계정의 항목만 표시합니다. 여러 기기 간 기록 동기화는 아직 구현되지 않았습니다. Google 로그인을 끈 로컬 개발 모드에서는 기존처럼 시험 API를 인증 없이 사용할 수 있습니다.

Flyway `V5__attempt_ownership.sql`은 기존 응시 기록을 삭제하지 않고 `user_id`를 비워 둡니다. 소유자가 없는 과거 기록은 Google 로그인 환경에서 어떤 계정에도 자동 귀속되지 않고 접근이 차단됩니다. 이 브라우저의 예전 로컬 기록도 계정별 목록에서 숨겨지며, 소유권 확인·연결 정책은 데이터 이전 전에 별도로 결정해야 합니다.

## 검증

```sh
cd backend
mvn test
```

일반 테스트는 이미지 경로 제한, 파일 형식, HTML 정제, 문항 검수를 검증합니다. PostgreSQL 통합 테스트는 별도의 테스트 DB가 있을 때 실행합니다.

```sh
# 예: 개발 DB 컨테이너에 전용 테스트 DB를 한 번 생성
docker compose exec postgres createdb -U skct skct_test
cd backend
TEST_DATABASE_URL=jdbc:postgresql://localhost:5432/skct_test mvn test
```

사용자/비밀번호가 다르면 `TEST_DATABASE_USER`, `TEST_DATABASE_PASSWORD`도 전달합니다. 통합 테스트는 고유 이름의 fixture 시험과 응시 기록을 생성합니다. 개발·운영 DB를 테스트에 지정하지 마세요.

```sh
cd frontend
npm run build
npx playwright install chromium
npm run test:e2e
# 백엔드가 실행 중이고 실제 문항이 등록되어 있을 때 전체 응시 흐름까지 검증
E2E_REAL_API=true npm run test:e2e
```

## Google Cloud 배포

운영 플랫폼은 Google Cloud입니다.

- 프런트엔드·백엔드 컨테이너: Cloud Run
- PostgreSQL: Cloud SQL for PostgreSQL
- 문항 이미지: Cloud Storage
- 컨테이너 이미지: Artifact Registry
- OAuth 및 DB 비밀값: Secret Manager

Cloud Run에는 Nginx 프런트엔드를 인그레스 컨테이너, Spring Boot 백엔드를 `localhost:8081` 사이드카로 묶은 단일 서비스를 배포합니다. 이 구조는 백엔드를 별도 공개 서비스로 노출하지 않으며 OAuth와 세션을 동일 출처로 유지합니다.

### Cloud SQL 연결과 로그인 세션

백엔드에는 Cloud SQL Java Connector와 Spring Session JDBC가 포함되어 있습니다. 로컬에서는 기존 TCP JDBC 주소를 그대로 사용하고, Cloud Run에는 다음 형식의 `DATABASE_URL`을 설정합니다.

```dotenv
DATABASE_URL=jdbc:postgresql:///skct?cloudSqlInstance=PROJECT_ID:REGION:INSTANCE_NAME&socketFactory=com.google.cloud.sql.postgres.SocketFactory
POSTGRES_USER=nacho_app
POSTGRES_PASSWORD=...
DB_MAX_POOL_SIZE=5
SESSION_TIMEOUT=50h
SESSION_COOKIE_SECURE=true
```

Cloud Run 서비스 계정에는 **Cloud SQL Client** 역할이 필요합니다. Connector는 애플리케이션 기본 사용자 인증 정보(ADC)를 사용하므로 서비스 계정 키 파일을 컨테이너에 넣지 않습니다. DB 비밀번호는 Secret Manager에서 환경변수로 주입합니다. 운영 DB와 같은 리전에 Cloud Run을 배치하고, 인스턴스 연결 수에 맞춰 `DB_MAX_POOL_SIZE × Cloud Run 최대 인스턴스 수`를 제한하세요.

로그인 세션은 인스턴스 메모리가 아닌 PostgreSQL의 `spring_session`, `spring_session_attributes` 테이블에 저장됩니다. Flyway `V4__jdbc_sessions.sql`이 테이블을 만들며 Spring의 자동 스키마 초기화는 비활성화되어 있습니다. Flyway V5는 응시 기록에 사용자 ID를 추가합니다. 로그인 쿠키 `JSESSIONID`에도 `SESSION_TIMEOUT`과 같은 유효기간(기본 50시간)을 적용하므로 브라우저를 닫았다가 다시 열어도 쿠키가 만료되기 전에는 로그인 상태가 유지됩니다. 서버 세션의 미접속 만료 시간도 기본 50시간이며, 로그아웃하면 쿠키와 서버 세션을 즉시 삭제합니다. 설정 변경 전에 발급된 쿠키는 다시 로그인해야 새 유효기간이 적용됩니다.

### Cloud Storage 이미지 저장소

운영 버킷은 공개하지 않고 Cloud Run 서비스 계정에 버킷 단위 **Storage Object User** 역할을 부여합니다. 애플리케이션은 ADC로 인증하며 이미지는 계속 `/api/media/{id}`를 통해 제공합니다.

```dotenv
STORAGE_TYPE=gcs
GOOGLE_CLOUD_PROJECT=PROJECT_ID
GCS_BUCKET=BUCKET_NAME
GCS_OBJECT_PREFIX=media
```

GCS 객체는 `media/<SHA-256>.<확장자>` 형식이며 생성 사전조건을 사용해 기존 객체를 덮어쓰지 않습니다. DB에는 GCS URL 대신 기존 저장소 키가 유지되므로 로컬 미디어 파일을 같은 접두사 아래 복사하면 기존 `/api/media/{id}` 주소가 바뀌지 않습니다. `STORAGE_TYPE=local`인 Compose 개발 환경은 기존처럼 named volume을 사용합니다.

운영 이미지 버킷과 리전은 `deploy/gcp/env.local`에 설정합니다. CDN·보존 정책과 기존 `media_data` 이전 시점은 아직 미결입니다.

### Artifact Registry 빌드와 Cloud Run 배포

배포 파일은 `deploy/gcp/`에 있습니다. `deploy/gcp/env.example`을 `env.local`로 복사하고 실제 프로젝트·리소스 값을 입력하세요. 현재 환경은 서울 리전(`asia-northeast3`)을 사용합니다.

먼저 필요한 API와 Docker 저장소를 준비합니다. 이미 존재하는 리소스는 중복 생성하지 마세요.

```sh
gcloud config set project PROJECT_ID
gcloud services enable artifactregistry.googleapis.com cloudbuild.googleapis.com \
  run.googleapis.com sqladmin.googleapis.com storage.googleapis.com secretmanager.googleapis.com
gcloud artifacts repositories create nacho \
  --repository-format=docker --location=asia-northeast3
```

`nacho-runtime@PROJECT_ID.iam.gserviceaccount.com` 같은 전용 런타임 서비스 계정을 만들고 다음 권한을 부여합니다.

- 프로젝트: `roles/cloudsql.client`
- 이미지 버킷: `roles/storage.objectUser`
- DB 비밀번호, Google OAuth 자격 증명, 관리자 키 Secret 각각: `roles/secretmanager.secretAccessor`

Secret Manager에는 기본적으로 `nacho-db-password`, `nacho-google-client-id`, `nacho-google-client-secret`, `nacho-admin-token` 네 Secret이 있어야 합니다. 평문 값이나 서비스 계정 키 파일은 저장소와 컨테이너 이미지에 넣지 마세요.

빌드에는 전용 `nacho-build` 서비스 계정을 사용합니다. 이 계정에는 Artifact Registry 저장소 단위 Writer, 전용 비공개 소스 버킷의 Object Viewer, 프로젝트의 Logging Log Writer만 부여합니다. 소스 버킷은 7일 후 삭제 수명 주기 정책을 사용합니다. 빌드를 제출하는 사용자는 이 서비스 계정에 대한 Service Account User 권한이 필요합니다.

두 이미지를 빌드하고 Artifact Registry에 올리려면 설정을 읽은 뒤 고유 태그를 지정합니다. 스크립트는 `.gcloudignore`에 로컬 설정·스냅샷이 포함되지 않았는지 먼저 확인합니다.

```sh
set -a
. deploy/gcp/env.local
set +a
IMAGE_TAG="manual-$(date -u +%Y%m%d%H%M%S)" ./deploy/gcp/build.sh
```

출력된 `IMAGE_TAG`를 `env.local`에 반영한 다음 배포합니다. 빌드 계정·소스 버킷 이름을 변경해야 하면 `BUILD_SERVICE_ACCOUNT`, `BUILD_SOURCE_BUCKET` 환경변수를 지정할 수 있습니다.

```sh
set -a
. deploy/gcp/env.local
set +a
./deploy/gcp/deploy.sh
```

`APP_BASE_URL`이 비어 있으면 스크립트가 첫 배포의 Cloud Run URL을 조회해 OAuth URL을 교정한 두 번째 리비전을 배포합니다. 출력된 `/login/oauth2/code/google` 주소를 Google OAuth의 승인된 리디렉션 URI에 등록하세요. `deploy/gcp/env.local`은 실제 비밀값을 담지는 않지만 환경별 식별자가 들어가므로 커밋하지 않는 것을 권장합니다.

배포 템플릿은 Cloud Run Invoker IAM 검사를 비활성화해 공개 접근을 유지합니다. 현재 시험 서비스는 `https://nacho-tjyx5wi2nq-du.a.run.app`이며 Google 브라우저 로그인이 정상 동작함을 확인했습니다. 앱의 시험 API는 로그인 세션을 요구하고 관리자 API는 별도의 `nacho-admin-token` Secret을 요구합니다. 공개 접근을 되돌리려면 `gcloud run services update nacho --project nacho-509304 --region asia-northeast3 --invoker-iam-check`를 실행하고 템플릿의 `run.googleapis.com/invoker-iam-disabled` annotation도 제거하세요. 과거 기록의 계정 연결 정책은 아직 미결입니다.

배포 템플릿은 최소 인스턴스 `CLOUD_RUN_MIN_INSTANCES`(기본 0), 최대 인스턴스 `CLOUD_RUN_MAX_INSTANCES`(기본 5), 인스턴스당 DB 연결 5개를 사용하므로 DB 연결은 최대 인스턴스 × 5개입니다. Cloud SQL 연결 한도에 맞춰 함께 조정하세요. 기동 CPU 부스트를 켜 두어 JVM 기동 시간을 줄입니다. 최소 인스턴스는 유휴 상태에서도 인스턴스당 하루 약 $1가 과금되지만 첫 접속의 약 20초 콜드 스타트를 없앱니다. 운영 환경은 2026-10-08부터 최소 2개·최대 10개로 운영합니다. 새 Cloud SQL DB에는 Flyway가 스키마를 만들지만 문항 데이터와 기존 이미지 객체는 자동 이전되지 않습니다.

현재 미결 항목은 콘텐츠 사용 범위와 운영 모니터링입니다. Cloud SQL은 Free Trial로 유지하며 유료 전환하지 않습니다. Free Trial은 자동 백업과 PITR을 지원하지 않으므로, 승인된 백업 7회·PITR 로그 7일 정책은 현재 적용할 수 없습니다. 런타임 계정의 Storage Object User 권한은 이미지 버킷에만 부여합니다.

### 커스텀 도메인

`nacho-test.online`은 Porkbun DNS를 사용합니다. 서울 Cloud Run 서비스 `nacho` 앞에 전역 외부 Application Load Balancer, 서버리스 NEG, Google 관리형 TLS 인증서와 HTTP→HTTPS 리디렉션을 구성했습니다. 고정 IP는 `34.102.211.28`입니다. 리디렉션 URL 맵은 [`deploy/gcp/http-redirect.yaml`](deploy/gcp/http-redirect.yaml)에 보관합니다. Load Balancer 요금이 발생할 수 있습니다.

Porkbun 루트(Host 빈칸) A 레코드는 `34.102.211.28` 하나입니다. Google Auth Platform 승인된 도메인과 OAuth 웹 클라이언트 승인된 리디렉션 URI에는 각각 `nacho-test.online`, `https://nacho-test.online/login/oauth2/code/google`이 등록되어 있습니다. 기존 `run.app` URI는 유지합니다.

TLS 인증서가 `ACTIVE`이고 새 도메인의 HTTPS 200 응답과 OAuth 시작 요청의 새 콜백 URI를 확인했습니다. `deploy/gcp/env.local`의 `APP_BASE_URL`은 `https://nacho-test.online`로 설정합니다. 사용자의 실제 브라우저 Google 로그인 완료 여부는 별도 확인이 필요합니다.

### 문항·이미지 전용 이전

로컬 사용자·응시 기록은 클라우드로 옮기지 않습니다. 현재 Cloud SQL에는 로컬 시험 11개·문항 1,100개·이미지 메타데이터 1,211개만 이전했으며, 클라우드 Google 로그인 사용자는 보존했습니다. 로컬 원본 데이터는 삭제하지 않았습니다.

재현할 때는 로컬 프런트엔드와 백엔드를 멈추고 PostgreSQL만 실행한 상태에서 콘텐츠 전용 스냅샷을 만듭니다. `migration-output/`은 Git에서 제외되며 소유자 전용 권한으로 생성됩니다.

```sh
docker compose stop frontend backend
./deploy/gcp/export-content-only.sh
docker compose start backend frontend
```

스냅샷에는 `exams`, `media`, `questions`의 데이터만 담긴 `content.dump`, 이미지 파일, 행 수와 SHA-256 체크섬이 들어갑니다. 각 시험의 1–100번 문항과 이미지 파일·DB 키의 일치를 검사합니다. `users`, `attempts`, `attempt_questions` 및 세션 데이터는 포함되지 않습니다.

Cloud SQL 인증용 로컬 ADC로 로그인한 뒤 환경값을 읽어 가져옵니다. `gcloud`, `cloud-sql-proxy`, `psql`, `pg_restore`가 PATH에 없다면 각각 `GCLOUD_BIN`, `CLOUD_SQL_PROXY_BIN`, `PSQL_BIN`, `PG_RESTORE_BIN`으로 절대 경로를 지정하세요.

```sh
gcloud auth application-default login
set -a
. deploy/gcp/env.local
set +a
./deploy/gcp/import-content-only.sh migration-output/content-UTC_TIMESTAMP
```

가져오기 스크립트는 체크섬과 덤프 대상 3개 테이블을 확인하고, Cloud SQL의 콘텐츠 테이블과 응시 테이블이 비어 있으며 Flyway V5가 적용된 경우에만 진행합니다. 이미지는 비공개 GCS 버킷에 덮어쓰기 없이 복사하고 객체 이름을 전수 대조합니다. DB 행은 단일 트랜잭션으로 복원하며 기존 Google 사용자 행을 변경하지 않습니다. 완료된 DB에 재실행하면 빈 테이블 검사에서 중단됩니다.

기존 `export-local-data.sh`와 `import-data.sh`는 사용자·응시 기록을 포함하는 전체 이전용입니다. 현재의 비어 있지 않은 Cloud SQL DB에는 사용하지 마세요. Free Trial에는 자동 백업·PITR이 없으므로 로컬 원본과 콘텐츠 스냅샷을 보관하고 데이터 복구 위험을 인지해야 합니다.

가져오기 후 로그인한 브라우저에서 시험 목록과 문제 이미지를 확인하세요. CLI에서는 비로그인 시험 API가 계속 401을 반환하는 것이 정상입니다.

### Free Trial 데이터 보존

Cloud SQL Free Trial은 자동 백업·PITR을 제공하지 않습니다. 2026-09-22에 `nacho` DB 전체를 전용 비공개 서울 리전 버킷의 `manual-db-export/20260922T063922Z/nacho.sql.gz`로 일회성 SQL 내보내기 했습니다. 압축 검증과 주요 테이블 행 수 대조를 마쳤으며, 내보내기에만 필요했던 Cloud SQL 서비스 계정의 버킷 쓰기 권한은 회수했습니다. 이 파일에는 Google 사용자와 응시 기록이 포함되므로 외부에 공유하지 마세요. Cloud Storage SQL 사본은 자동 백업이나 PITR을 대체하지 않으며, 실제 복원 시험·주기적 내보내기·보존 기간은 미결입니다. 자세한 상태는 [검증 기록](docs/VERIFICATION.md)을 참고하세요.

추가 정책과 운영 전 남은 작업은 [DECISIONS.md](docs/DECISIONS.md), 데이터 흐름은 [ARCHITECTURE.md](docs/ARCHITECTURE.md)를 참고하세요.

현재 전체 과목의 기준과 분류 결과는 [공식 분류표](docs/problems-classification.md)와 [전체 분류 검토 기록](docs/classification-review.md)을 참고하세요.
