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

`/admin`에서 `.env`의 `ADMIN_TOKEN`을 입력하면 수동 재가져오기, 검수 목록 조회, 이미지 업로드가 가능합니다. 키는 브라우저 저장소에 보관하지 않습니다. 업로드는 JPEG/PNG/GIF/WebP, 파일당 10MB까지 지원합니다. 업로드 응답의 `/api/media/{id}` URL로 이미지를 확인할 수 있습니다. 문항에 새 이미지를 연결하는 편집 기능은 아직 없습니다.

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
| `QUESTION_SOURCE`                          | 백엔드 작업 디렉터리 기준 `../question_images`                                                                   |
| `MEDIA_ROOT`                               | 백엔드 작업 디렉터리 기준 `../.local/media`                                                                      |
| `STORAGE_TYPE`                             | `local`. 다른 구현은 아직 미제공                                                                                 |
| `IMPORT_ON_STARTUP`                        | 로컬 `false`, Compose `true`                                                                                     |
| `ADMIN_TOKEN`                              | 로컬 기본 공백이면 관리자 API 비활성화                                                                           |
| `EXAM_DURATION_MINUTES`                    | 시험 목록에 저장하는 전체 기준 시간 `75`. 실제 진행은 영역별 15분을 서버에서 강제                                |
| `API_PROXY_TARGET`                         | Vite API 대상 `http://localhost:8081`                                                                            |
| `GOOGLE_AUTH_ENABLED`                      | Google 로그인 활성화 여부. 자격 증명 설정 후 `true`                                                              |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google Cloud Console의 웹 애플리케이션 OAuth 클라이언트 자격 증명                                                |
| `GOOGLE_REDIRECT_URI`                      | Google 승인된 리디렉션 URI와 정확히 일치해야 함. Compose 기본값 `http://localhost:8080/login/oauth2/code/google` |
| `APP_FRONTEND_URL`                         | 로그인 성공·실패 후 돌아갈 프론트엔드 주소                                                                       |

재가져오기는 기존 시험의 기준 시간도 갱신합니다. 시험은 5개 영역 × 15분으로 총 75분이며, 영역 간 남은 시간은 이월되지 않습니다.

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
| `POST /api/exams/{id}/attempts`                       | 응시 생성, 응시 ID와 비밀 토큰 반환                 |
| `GET /api/attempts/{id}`                              | 현재 영역 문제·영역 마감 시각·전체 진행 상태 조회   |
| `GET /api/attempts/{id}/status`                       | 응시기록에서 서버의 제출 완료 여부와 점수 확인      |
| `PUT /api/attempts/{id}/answers/{questionId}`         | `{ "selected": [1], "flagged": false }` 저장        |
| `POST /api/attempts/{id}/sections/{section}/complete` | 현재 영역 확정 제출 및 다음 영역 시작               |
| `POST /api/attempts/{id}/submit`                      | 멱등 제출·채점                                      |
| `GET /api/attempts/{id}/result`                       | 제출 후 정답·해설 조회                              |
| `GET /api/media/{id}`                                 | 이미지 제공                                         |
| `POST /api/admin/imports`                             | 서버에 마운트된 원본 재가져오기                     |
| `GET /api/admin/issues`                               | 검수 목록                                           |
| `POST /api/admin/media`                               | `multipart/form-data`의 `file` 이미지 업로드        |

응시 API에는 `X-Attempt-Token`, 관리자 API에는 `X-Admin-Token` 헤더가 필요합니다. 응시 토큰은 브라우저 로컬 저장소, 토큰 해시는 DB에 보관합니다. 응시 링크만으로 타인의 기록을 조회할 수 없습니다. Google 최초 로그인 시 회원 계정이 생성되며 서버 세션으로 화면 접근을 제어합니다. 기존 응시 기록을 회원에게 귀속하고 여러 기기에서 동기화하는 기능은 아직 구현되지 않았습니다.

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

## Google Cloud 배포 방향

운영 플랫폼은 Google Cloud로 확정했습니다. 현재 Docker 기반 구성을 다음 서비스로 이전할 예정입니다.

- 프런트엔드·백엔드 컨테이너: Cloud Run
- PostgreSQL: Cloud SQL for PostgreSQL
- 문항 이미지: Cloud Storage
- 컨테이너 이미지: Artifact Registry
- OAuth 및 DB 비밀값: Secret Manager

이미지 이전은 `MediaStorage` 인터페이스의 `put`, `get`을 구현한 Google Cloud Storage 어댑터를 추가하고 `STORAGE_TYPE`으로 선택합니다. DB에는 공급자 URL이 아닌 저장소 키가 보관되므로 기존 객체를 같은 키로 복사하면 `/api/media/{id}` 주소를 유지할 수 있습니다. Google Cloud 프로젝트 ID, 리전, 도메인, Cloud Run 서비스 분리 방식과 배포 파이프라인은 아직 미결입니다.

추가 정책과 운영 전 남은 작업은 [DECISIONS.md](docs/DECISIONS.md), 데이터 흐름은 [ARCHITECTURE.md](docs/ARCHITECTURE.md)를 참고하세요.
