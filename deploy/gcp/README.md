# Google Cloud 백엔드 배포

웹은 Vercel의 `pickip-lab/pickip-web` `main`에서 자동 배포합니다. 백엔드는 이 저장소의 `main`에 반영된 커밋을 GitHub Actions에서 테스트한 뒤 Google Cloud VM `pickip-api-1`로 배포합니다. PostgreSQL과 API, Caddy는 VM의 Compose 프로젝트 `gcp`에서 실행합니다. `gcp_postgres_data`와 `gcp_caddy_data` 볼륨은 배포 사이에 유지됩니다.

운영 주소는 웹 `https://pickip-web.vercel.app`, API `https://api.34-64-170-32.sslip.io`입니다. 웹의 `/api/*`는 Vercel에서 API 주소로 전달합니다. VM의 80·443만 공개하고, SSH는 IAP로만 접속합니다. DB 5432와 API 8080은 공개하지 않습니다.

## 최초 준비

1. VM에 Docker와 Compose를 설치하고, IAP SSH 접속을 확인합니다. Google Cloud 프로젝트는 `pickip-prod-2026`, 영역은 `asia-northeast3-c`입니다.
2. VM에 `/srv/pickip/shared/deploy.env`를 root 소유, 권한 `600`으로 만듭니다. [예시](env.example)의 모든 항목을 채웁니다. `API_HOST`와 `WEB_HOST`는 스킴 없이 각각 `api.34-64-170-32.sslip.io`, `pickip-web.vercel.app`로 지정합니다. `POSTGRES_PASSWORD`, `JWT_SECRET`, `PLATFORM_CREDENTIAL_KEY`는 각각 별도의 난수로 만듭니다. `PLATFORM_CREDENTIAL_KEY`는 정확히 32바이트를 Base64로 인코딩합니다. 실제 값은 GitHub에 올리지 않습니다.
3. Kakao Developers에 `https://<API_HOST>/api/v1/auth/oauth/kakao/callback`을 등록하고 실제 `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`을 설정합니다. Slack 연결 시에도 실제 앱 자격 증명과 `https://<API_HOST>/api/v1/platform-connections/slack/callback` 등록이 필요합니다.
4. Google Cloud Workload Identity Pool `pickip-github`, OIDC provider `backend-main`, 서비스 계정 `pickip-deployer@pickip-prod-2026.iam.gserviceaccount.com`을 만듭니다. Provider는 GitHub Actions 발급자를 신뢰하되 `pickip-lab/pickip-backend`의 `main` push만 허용합니다. 서비스 계정에는 VM SSH 메타데이터를 갱신하고 IAP 포트 22로 접속하는 데 필요한 권한만 부여합니다. VM에 서비스 계정이 연결되어 있다면 그 계정에 대한 `iam.serviceAccounts.actAs`도 필요합니다. GitHub에는 장기 보관 서비스 계정 키를 저장하지 않습니다.
5. 기존 수동 배포에서 이전한다면 `/srv/pickip/current`를 이전 백엔드 소스 경로로 연결합니다. 첫 자동 배포가 실패할 때 이전 Compose 구성으로 되돌리는 데 사용합니다.

## 자동 배포

[`backend-ci.yml`](../../.github/workflows/backend-ci.yml)은 PR에서 테스트와 Docker 이미지 빌드를 실행합니다. `main` push에서는 같은 검사를 통과한 뒤 GitHub OIDC로 Google Cloud 자격을 얻고, 소스 아카이브와 [`activate-release.sh`](activate-release.sh)를 IAP를 통해 VM에 전송합니다. 릴리스는 `/srv/pickip/releases/<커밋 SHA>`에 풀고 `gcp` Compose 프로젝트를 갱신합니다. API 상태 검사가 성공하면 `/srv/pickip/current`를 새 릴리스로 바꿉니다. 실패하면 이전 Compose 구성으로 되돌립니다.

웹은 `pickip-web` 저장소의 Git 연동으로 배포되며, PR에는 미리보기 배포가 생성됩니다. 웹 주소가 바뀌면 VM의 `WEB_HOST`를 새 호스트로 바꾸고 API를 재시작한 뒤 카카오 로그인과 쿠키 복구를 다시 확인합니다.

## Discord 운영 연동

1. [Discord 앱 설정](../../docs/discord-connection/README.md)에 따라 애플리케이션을 구성하고 OAuth2 Redirects에 `https://<API_HOST>/api/v1/platform-connections/discord/callback`을 등록합니다.
2. VM의 `/srv/pickip/shared/deploy.env`에 `DISCORD_CLIENT_ID`, `DISCORD_CLIENT_SECRET`, `DISCORD_BOT_TOKEN`을 설정합니다. Gateway까지 활성화할 때 `DISCORD_ENABLED=true`, `DISCORD_GATEWAY_ENABLED=true`로 지정합니다. 기존 환경에는 기본값 `false`가 적용됩니다.
3. 운영 배포와 헬스 확인 후 테스트 Guild를 연결하고, Discord에서 등록한 Reaction Rule의 이모지를 눌러 PICKIP 보관함에 메시지가 생성되는지 확인합니다.

Gateway는 현재 단일 API 인스턴스에서 실행합니다. 재연결과 이벤트 대기열에 관한 제한은 [Discord 운영 상태](../../docs/discord-connection/README.md#gateway-운영-상태와-재시도)에서 확인할 수 있습니다.

## 운영

- 상태 확인: `https://<API_HOST>/actuator/health`에서 `{"status":"UP"}`를 확인합니다.
- API 로그: `sudo docker compose --project-name gcp --env-file /srv/pickip/shared/deploy.env -f /srv/pickip/current/deploy/gcp/compose.yaml logs --tail=100 api`
- DB 백업: `sudo docker compose --project-name gcp --env-file /srv/pickip/shared/deploy.env -f /srv/pickip/current/deploy/gcp/compose.yaml exec -T db pg_dump -U pickip -Fc pickip > pickip-$(date +%F).dump`. 백업을 VM 밖으로 복사하고 복원도 연습합니다.
- 수동 복구: 정상 동작했던 릴리스의 Compose 파일로 `up -d --build --remove-orphans`를 실행하고 `/srv/pickip/current`를 그 릴리스로 연결합니다. Flyway DB 변경은 애플리케이션 되돌리기만으로 되돌아가지 않으므로, 호환되지 않는 마이그레이션에는 별도 복구 계획이 필요합니다.
- AWS 이전: PostgreSQL 덤프와 `PLATFORM_CREDENTIAL_KEY`를 안전하게 옮기고, DNS와 OAuth 리다이렉트 URI를 새 주소로 변경합니다. 최종 덤프 전에 쓰기를 중단합니다.
