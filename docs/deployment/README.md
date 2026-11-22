# 백엔드 배포

Google Cloud 단일 VM 구성과 운영 절차는 [Google Cloud VM 배포](../../deploy/gcp/README.md)를 참고합니다.

모바일 앱의 실제 카카오 로그인에는 휴대폰과 카카오가 접근할 수 있는 공개 HTTPS 백엔드 주소가 필요합니다. 루트 `Dockerfile`은 Java 21 애플리케이션을 빌드하고 비관리자 사용자로 실행합니다. 이미지의 기본 프로필은 `prod`이며, 개발용 기본 비밀키를 사용하지 않습니다.

## 컨테이너 호스팅 공통 설정

1. 데이터를 유지할 수 있는 PostgreSQL 17을 준비하고, 가능하면 백엔드와 같은 사설 네트워크로 연결합니다. 로컬 개발용 `compose.yaml`의 고정 비밀번호는 배포에 사용하지 않습니다.
2. `pickip-backend` 저장소의 `main`을 호스팅 서비스에 연결합니다. 루트 `Dockerfile`로 이미지를 빌드합니다.
3. 아래 환경변수를 호스팅 서비스의 비밀값 저장 기능에 설정합니다. `PORT`를 호스팅 서비스가 제공하면 Spring Boot가 해당 포트로 실행됩니다. 제공하지 않으면 8080을 사용합니다.

```text
SPRING_DATASOURCE_URL=jdbc:postgresql://<사설 DB 호스트>:5432/<DB 이름>
SPRING_DATASOURCE_USERNAME=<DB 사용자>
SPRING_DATASOURCE_PASSWORD=<DB 비밀번호>
JWT_SECRET=<openssl rand -base64 32 결과>
PLATFORM_CREDENTIAL_KEY=<openssl rand -base64 32 결과>
KAKAO_CLIENT_ID=<카카오 REST API 키>
KAKAO_CLIENT_SECRET=<카카오 로그인 Client Secret>
KAKAO_REDIRECT_URI=https://<백엔드 공개 주소>/api/v1/auth/oauth/kakao/callback
APP_REDIRECT_URI=pickip://auth/callback
PLATFORM_APP_REDIRECT_URI=pickip://platform/callback
```

`JWT_SECRET`과 `PLATFORM_CREDENTIAL_KEY`는 각각 별도로 생성합니다. 비밀값을 Git 또는 모바일 앱의 `EXPO_PUBLIC_` 변수에 넣지 않습니다. 운영 중 `PLATFORM_CREDENTIAL_KEY`를 바꾸면 저장된 플랫폼 자격 증명을 복호화할 수 없으므로 재연결 또는 데이터 이전이 필요합니다.

현재 백엔드가 Slack 설정도 필수로 읽으므로, Slack 앱을 아직 만들지 않았다면 아래 값은 임시로 설정할 수 있습니다. 이 상태에서는 Slack 연결이 동작하지 않습니다. 실제 서비스 공개 전 Slack 앱의 Client ID, Client Secret, Signing Secret, Redirect URI로 교체합니다.

```text
SLACK_CLIENT_ID=unconfigured
SLACK_CLIENT_SECRET=unconfigured
SLACK_SIGNING_SECRET=unconfigured
SLACK_REDIRECT_URI=https://<백엔드 공개 주소>/api/v1/platform-connections/slack/callback
```

4. 헬스 검사 경로를 `/actuator/health`로 설정합니다. `https://<백엔드 공개 주소>/actuator/health`가 `{"status":"UP"}`를 반환하는지 확인합니다.
5. 카카오디벨로퍼스의 **앱 → 플랫폼 키 → REST API 키 → 카카오 로그인 리다이렉트 URI**에 `KAKAO_REDIRECT_URI`와 완전히 동일한 HTTPS 주소를 추가합니다. 공개 주소가 정해지기 전의 로컬 개발용 `http://localhost:8080/api/v1/auth/oauth/kakao/callback`은 실기기 로그인에 사용할 수 없습니다.
6. 모바일 앱의 `EXPO_PUBLIC_API_BASE_URL`을 백엔드 공개 HTTPS 주소로 설정하고 개발 빌드에서 로그인을 검증합니다. `pickip://auth/callback`은 카카오 콘솔이 아닌 앱으로 돌아오는 URI입니다.

Slack 이벤트를 지속적으로 수집하려면 백엔드와 DB가 이벤트 수신 시 사용 가능한지 확인해야 합니다. 유휴 상태에서 서비스를 중지하는 호스팅은 OAuth 또는 Webhook 응답이 지연될 수 있으므로 실제 연동으로 검증합니다.
