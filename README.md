# PICKIP

Pick it, Keep it.

PICKIP은 Slack 등의 메신저에서 Emoji Reaction으로 중요한 메시지를 수집하고 분류하는 개인 메시지 보관함입니다.

현재 MVP는 Slack의 `reaction_added` 이벤트를 이용한 메시지 수집을 목표로 합니다.

## Tech Stack

- Java 21
- Spring Boot 4.1.1
- Gradle
- PostgreSQL 17
- Flyway
- Testcontainers
- Docker Compose

## Prerequisites

- Java 21
- Docker Desktop
- Docker Compose

설치 상태를 확인합니다.

```bash
java -version
docker --version
docker compose version
./gradlew --version
```

## Run Locally

PostgreSQL을 실행합니다.

```bash
docker compose up -d
```

컨테이너 상태를 확인합니다.

```bash
docker compose ps
```

애플리케이션을 실행합니다.

```bash
./gradlew bootRun
```

다른 터미널에서 Health endpoint를 확인합니다.

```bash
curl http://localhost:8080/actuator/health
```

정상 응답은 다음과 같습니다.

```json
{"status":"UP"}
```

개발을 마치면 PostgreSQL을 정지합니다.

```bash
docker compose down
```

> `docker compose down -v`는 로컬 PostgreSQL 데이터를 삭제하므로 주의해야 합니다.

## Test

Docker Desktop이 실행된 상태에서 테스트합니다.

```bash
./gradlew clean test
```

통합 테스트는 Testcontainers를 사용하여 격리된 임시 PostgreSQL 컨테이너를 실행합니다.

## Configuration

환경별 설정 파일은 다음과 같습니다.

| Environment | Configuration file |
|---|---|
| Common | `src/main/resources/application.yaml` |
| Local | `src/main/resources/application-local.yaml` |
| Test | `src/test/resources/application-test.yaml` |

로컬 데이터베이스 설정은 다음 환경변수로 변경할 수 있습니다.

| Variable | Local default |
|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/pickip` |
| `DB_USERNAME` | `pickip` |
| `DB_PASSWORD` | `pickip_local` |

필요한 환경변수의 예시는 `.env.example`에서 확인할 수 있습니다. Spring Boot는 `.env` 파일을 자동으로 읽지 않으므로, 값을 변경하려면 셸이나 IDE 실행 설정에 환경변수를 지정해야 합니다.

실제 비밀번호나 외부 플랫폼 토큰이 들어 있는 `.env` 파일은 Git에 커밋하지 않습니다.
