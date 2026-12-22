# Authentication

PICKIP의 소셜 로그인, 토큰 정책, 환경 설정 및 API 사용 방법을 설명합니다.

현재는 Kakao Login을 지원합니다. 소셜 로그인 연동은 `SocialOAuthClient` 인터페이스로 분리되어 있어 이후 Naver 구현을 추가할 수 있습니다.

## Environment Variables

| Variable | Description | Local default |
|---|---|---|
| `JWT_SECRET` | Base64로 인코딩한 JWT 서명 키(디코딩 기준 32바이트 이상) | local-only key |
| `KAKAO_CLIENT_ID` | Kakao REST API key | local placeholder |
| `KAKAO_CLIENT_SECRET` | Kakao Client Secret | local placeholder |
| `KAKAO_REDIRECT_URI` | 서버의 Kakao callback URI | `http://localhost:8080/api/v1/auth/oauth/kakao/callback` |
| `APP_REDIRECT_URI` | 허용할 모바일 앱 callback URI | `pickip://auth/callback` |
| `WEB_REDIRECT_URI` | 허용할 웹 로그인 callback URI | `http://localhost:5173/auth/callback` |
| `WEB_ORIGIN` | 웹 인증 요청에 허용할 Origin | `http://localhost:5173` |
| `WEB_REFRESH_COOKIE_SECURE` | 웹 Refresh Cookie에 Secure 적용 | 운영 `true`, 로컬 프로필 `false` |

운영 환경에서 사용할 JWT secret은 다음 명령으로 생성할 수 있습니다.

```bash
openssl rand -base64 32
```

환경변수 예시는 프로젝트 루트의 `.env.example`에서 확인할 수 있습니다. Spring Boot는 `.env` 파일을 자동으로 읽지 않으므로 셸이나 IDE 실행 설정을 통해 주입해야 합니다.

## Kakao Developers Setup

1. Kakao Developers에서 애플리케이션을 생성합니다.
2. 제품 설정에서 Kakao Login을 활성화합니다.
3. REST API key를 `KAKAO_CLIENT_ID`로 설정합니다.
4. Client Secret을 활성화하고 `KAKAO_CLIENT_SECRET`으로 설정합니다.
5. Redirect URI에 `KAKAO_REDIRECT_URI`와 동일한 값을 등록합니다.
6. 동의 항목에서 서비스에 필요한 프로필 및 이메일 항목을 설정합니다.

로컬 기본 callback URI는 다음과 같습니다.

```text
http://localhost:8080/api/v1/auth/oauth/kakao/callback
```

## Login Flow

모바일 로그인은 Authorization Code와 PKCE를 사용합니다.

1. 앱이 PKCE `codeVerifier`와 `codeChallenge`를 생성합니다.
2. 앱이 로그인 시작 API에 `codeChallenge`와 앱 callback URI를 전달합니다.
3. 서버가 로그인 시도와 OAuth state를 저장하고 Kakao 로그인 화면으로 이동시킵니다.
4. Kakao callback에서 인가 코드를 Access Token으로 교환하고 사용자 프로필을 조회합니다.
5. 서버가 PICKIP 사용자와 소셜 계정을 생성하거나 갱신합니다.
6. PICKIP 토큰 대신 짧게 만료되는 일회용 교환 코드만 앱 callback URI로 전달합니다.
7. 앱이 교환 코드와 `codeVerifier`를 서버로 보내 Access/Refresh Token을 발급받습니다.

서버는 일회용 `state`를 짧은 DB 트랜잭션에서 선점한 뒤 Kakao API를 호출합니다. 외부 호출 동안 DB 행 잠금을 유지하지 않습니다. 제공자 오류가 발생하면 같은 `state`를 재사용하지 않고 로그인 절차를 새로 시작합니다.

Access Token과 Refresh Token은 앱 callback URI에 포함하지 않습니다.

## Token Policy

| Item | Policy |
|---|---|
| Access Token | HS256 JWT, 15분 만료 |
| Refresh Token | Opaque Token, 30일 만료 |
| 로그인 요청 | 10분 만료 |
| 일회용 교환 코드 | 5분 만료, 한 번만 사용 가능 |
| Refresh Token 저장 | 원문 대신 SHA-256 해시 저장 |
| Refresh | 기존 Refresh Token 폐기 후 새 토큰 발급 |

## 웹 로그인

웹도 Kakao OAuth와 PKCE를 사용합니다. `authorize` 요청의 `appRedirectUri`에는 정확히 등록된 `WEB_REDIRECT_URI`를 전달합니다. callback에는 일회용 `code`와 로그인 요청에 저장된 공개 값 `codeChallenge`가 포함됩니다. 웹은 이 challenge에 대응하는 verifier를 찾아 `POST /api/v1/auth/web/exchange`로 교환합니다. Access Token은 응답 본문에, Refresh Token은 `HttpOnly; SameSite=Strict` 쿠키에 들어갑니다. 웹은 Access Token을 메모리에만 보관하고 페이지를 다시 열면 `POST /api/v1/auth/web/refresh`로 갱신합니다. 로그아웃은 `POST /api/v1/auth/web/logout`입니다.

웹 인증 POST 요청은 `WEB_ORIGIN`과 일치하는 `Origin` 헤더만 허용합니다. 쿠키의 경로는 `/api/v1/auth/web`이며 응답은 `Cache-Control: no-store`입니다. 로컬 개발에서는 Vite의 `/api` 프록시로 같은 출처 요청을 만들고, 운영에서는 HTTPS와 같은 출처의 리버스 프록시를 설정합니다. `WEB_REDIRECT_URI`와 `WEB_ORIGIN`은 운영 웹 주소로 함께 변경해야 합니다.

## API

| Method | Endpoint | Authentication | Description |
|---|---|---|---|
| `GET` | `/api/v1/auth/oauth/{provider}/authorize` | Public | 소셜 로그인 시작 |
| `GET` | `/api/v1/auth/oauth/{provider}/callback` | Public | 소셜 제공자 callback |
| `POST` | `/api/v1/auth/oauth/exchange` | Public | 일회용 코드를 PICKIP 토큰으로 교환 |
| `POST` | `/api/v1/auth/refresh` | Public | Refresh Token 회전 |
| `POST` | `/api/v1/auth/logout` | Public | Refresh Token 폐기 |
| `GET` | `/api/v1/auth/me` | Bearer Access Token | 현재 사용자 조회 |

### Start Kakao Login

```http
GET /api/v1/auth/oauth/kakao/authorize
    ?appRedirectUri=pickip://auth/callback
    &codeChallenge={PKCE_CODE_CHALLENGE}
```

서버는 Kakao 로그인 페이지로 `302 Found` 응답을 반환합니다.

### Exchange One-Time Code

Kakao 로그인이 완료되면 앱 callback URI로 전달된 일회용 코드를 교환합니다.

```http
POST /api/v1/auth/oauth/exchange
Content-Type: application/json

{
  "code": "one-time-exchange-code",
  "codeVerifier": "pkce-code-verifier",
  "deviceId": "ios-device-id"
}
```

```json
{
  "accessToken": "access-token",
  "refreshToken": "refresh-token",
  "tokenType": "Bearer",
  "accessTokenExpiresAt": "2026-10-27T10:15:00Z",
  "refreshTokenExpiresAt": "2026-11-26T10:00:00Z"
}
```

### Get Current User

```http
GET /api/v1/auth/me
Authorization: Bearer {ACCESS_TOKEN}
```

### Refresh Tokens

```http
POST /api/v1/auth/refresh
Content-Type: application/json

{
  "refreshToken": "refresh-token"
}
```

응답으로 새로운 Access Token과 Refresh Token을 반환합니다. 기존 Refresh Token은 즉시 폐기되므로 다시 사용할 수 없습니다.

### Logout

```http
POST /api/v1/auth/logout
Content-Type: application/json

{
  "refreshToken": "refresh-token"
}
```

## IntelliJ HTTP Client

애플리케이션과 PostgreSQL을 실행한 다음 [`http/auth.http`](../../http/auth.http)를 사용하면 다음 흐름을 순서대로 테스트할 수 있습니다.

1. Health Check
2. Kakao Login 시작
3. 일회용 코드 교환
4. 현재 사용자 조회
5. 토큰 갱신
6. 로그아웃
7. 폐기된 Refresh Token 재사용 차단
8. 미등록 앱 Redirect URI 차단

토큰 교환에 성공하면 HTTP Client가 Access Token과 Refresh Token을 전역 변수로 저장하여 다음 요청에서 자동으로 사용합니다.

## Database

인증 기능은 다음 테이블을 사용합니다.

- `users`
- `social_accounts`
- `refresh_tokens`
- `social_login_attempts`

모든 PK는 PostgreSQL `BIGINT IDENTITY`를 사용합니다. 테이블 사이에 물리적인 Foreign Key를 생성하지 않으며, 논리 참조는 서비스 트랜잭션에서 검증합니다.
