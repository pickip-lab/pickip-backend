# 백엔드 배포

모바일 앱의 실제 카카오 로그인에는 휴대폰과 카카오가 접근할 수 있는 공개 HTTPS 백엔드 주소가 필요합니다. 이 문서는 Railway의 PostgreSQL 서비스와 백엔드 서비스를 예로 들지만, `Dockerfile`은 다른 컨테이너 호스팅에서도 사용할 수 있습니다.

## 배포 전제

- 공개 HTTPS 주소가 정해지기 전에는 카카오 콘솔에 로컬 개발용 `http://localhost:8080/api/v1/auth/oauth/kakao/callback`만 등록합니다. 이 주소는 실기기 로그인에는 사용할 수 없습니다.
- 운영 서비스는 `SPRING_PROFILES_ACTIVE=prod`로 실행합니다. `local` 프로필의 개발용 JWT·암호화 키와 플랫폼 자리표시자 값은 공개 배포에 사용하지 않습니다.
- PostgreSQL은 공개 네트워크에 노출하지 않고, 백엔드와 같은 프로젝트의 사설 네트워크로 연결합니다.
- 비밀값은 호스팅 서비스의 환경변수로만 전달합니다. Git과 모바일 앱의 `EXPO_PUBLIC_` 변수에는 넣지 않습니다.

## Railway 예시

1. 프로젝트에 PostgreSQL 서비스를 추가합니다.
2. `pickip-backend` 저장소의 `main`을 백엔드 서비스 소스로 연결합니다. 루트 `Dockerfile`로 Java 21 애플리케이션을 빌드합니다.
3. 백엔드 서비스에 아래 환경변수를 설정합니다. `${{Postgres.*}}`는 PostgreSQL 서비스 이름이 `Postgres`일 때의 Railway 참조 문법입니다. 이름이 다르면 맞춰 변경합니다.

```text
SPRING_PROFILES_ACTIVE=prod
SPRING_DATASOURCE_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
SPRING_DATASOURCE_USERNAME=${{Postgres.PGUSER}}
SPRING_DATASOURCE_PASSWORD=${{Postgres.PGPASSWORD}}
JWT_SECRET=<openssl rand -base64 32 결과>
PLATFORM_CREDENTIAL_KEY=<openssl rand -base64 32 결과>
KAKAO_CLIENT_ID=<카카오 REST API 키>
KAKAO_CLIENT_SECRET=<카카오 로그인 Client Secret>
KAKAO_REDIRECT_URI=https://<백엔드 공개 주소>/api/v1/auth/oauth/kakao/callback
APP_REDIRECT_URI=pickip://auth/callback
PLATFORM_APP_REDIRECT_URI=pickip://platform/callback
```

현재 백엔드가 Slack 설정도 필수로 읽으므로, Slack 앱을 아직 만들지 않았다면 아래 값은 임시로 설정할 수 있습니다. 이 상태에서는 Slack 연결이 동작하지 않습니다. 실제 서비스 공개 전 Slack 앱의 Client ID, Client Secret, Signing Secret, Redirect URI로 교체합니다.

```text
SLACK_CLIENT_ID=unconfigured
SLACK_CLIENT_SECRET=unconfigured
SLACK_SIGNING_SECRET=unconfigured
SLACK_REDIRECT_URI=https://<백엔드 공개 주소>/api/v1/platform-connections/slack/callback
```

4. 백엔드 서비스의 HTTP 포트를 Railway가 제공하는 `PORT`로 연결합니다. 이 앱은 해당 환경변수를 읽습니다. 헬스 검사 경로는 `/actuator/health`로 설정합니다.
5. 공개 도메인을 발급받은 뒤 `https://<백엔드 공개 주소>/actuator/health`가 `{"status":"UP"}`를 반환하는지 확인합니다. 도메인을 발급받기 전에는 `KAKAO_REDIRECT_URI`의 호스트를 확정할 수 없으므로, 첫 배포 후 값을 갱신하고 재배포합니다.
6. 카카오디벨로퍼스의 **앱 → 플랫폼 키 → REST API 키 → 카카오 로그인 리다이렉트 URI**에 `KAKAO_REDIRECT_URI`와 완전히 동일한 HTTPS 주소를 추가합니다. 로컬 개발 주소는 유지해도 됩니다.
7. 모바일 앱의 `EXPO_PUBLIC_API_BASE_URL`을 백엔드 공개 HTTPS 주소로 설정하고 개발 빌드에서 로그인을 검증합니다. `pickip://auth/callback`은 카카오 콘솔이 아닌 앱으로 돌아오는 URI입니다.

`JWT_SECRET`과 `PLATFORM_CREDENTIAL_KEY`는 각각 별도로 생성합니다. 운영 중인 `PLATFORM_CREDENTIAL_KEY`를 바꾸면 저장된 플랫폼 자격 증명을 복호화할 수 없으므로 재연결 또는 데이터 이전이 필요합니다.

Railway Free 플랜은 시험용으로만 고려합니다. 제공 크레딧을 소진하면 서비스가 중지될 수 있고, 서버가 잠들면 Slack 이벤트 처리가 지연될 수 있습니다. 지속적인 이벤트 수집을 검증할 때는 항상 실행되는 환경이 필요합니다.
