# Google Cloud VM 배포

`deploy/gcp/compose.yaml`은 단일 VM용 구성입니다. PostgreSQL, API, 웹 컨테이너는 호스트에 포트를 게시하지 않고, Caddy만 80·443 포트로 공개합니다. 웹의 `/api/*`는 같은 출처에서 API로 전달합니다. `postgres_data`와 `caddy_data` 볼륨은 컨테이너를 다시 만들어도 유지됩니다.

## 최초 배포

1. VM의 고정 외부 IP를 가리키는 API와 웹 도메인 DNS를 준비하고, 웹 접근용 방화벽에서 80·443을 공개합니다. `5432`와 `8080`을 외부에 열지 않습니다. 임시 테스트 주소로 `api.<IPv4의 점을 하이픈으로 바꾼 값>.sslip.io`와 `app.<같은 값>.sslip.io`를 사용할 수 있습니다. 이 주소는 IP를 바꾸면 함께 바뀌므로 운영 도메인으로 사용하지 않습니다.
2. 백엔드 소스를 VM의 `~/pickip-backend`, 웹 소스를 `~/pickip-web`에 나란히 배치합니다. 비공개 저장소라면 각각 `git archive HEAD | gzip`으로 비밀값 없는 소스 묶음을 만들고, 아래처럼 IAP 경유로 전송한 뒤 VM에서 압축을 풉니다. Compose의 웹 빌드 경로는 이 디렉터리 구조를 사용합니다.

   ```sh
   gcloud compute scp pickip-backend.tar.gz pickip-web.tar.gz pickip-api-1:~/ \
     --project=pickip-prod-2026 --zone=asia-northeast3-c --tunnel-through-iap
   ```

3. `cp deploy/gcp/env.example deploy/gcp/.env`로 환경 파일을 만들고 `chmod 600 deploy/gcp/.env`를 적용합니다. `API_HOST`, `WEB_HOST`와 임의 생성한 DB 비밀번호를 넣습니다. `JWT_SECRET`과 `PLATFORM_CREDENTIAL_KEY`는 각각 별도의 `openssl rand -base64 32` 결과로 설정합니다. `PLATFORM_CREDENTIAL_KEY`는 정확히 32바이트를 Base64로 인코딩한 값이어야 합니다. 파일을 Git에 올리지 않습니다.
4. 저장소 루트에서 `sudo docker compose --env-file deploy/gcp/.env -f deploy/gcp/compose.yaml up -d --build`를 실행합니다. 처음에는 이미지 빌드와 HTTPS 인증서 발급으로 시간이 걸릴 수 있습니다.
5. `sudo docker compose --env-file deploy/gcp/.env -f deploy/gcp/compose.yaml ps`, `https://<API_HOST>/actuator/health`의 `{"status":"UP"}`, `https://<WEB_HOST>/`의 웹 화면을 확인합니다.

카카오 로그인은 `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`을 실제 값으로 바꾸고 카카오디벨로퍼스에 `https://<API_HOST>/api/v1/auth/oauth/kakao/callback`을 등록해야 동작합니다. Slack도 실제 앱 자격 증명과 같은 호스트의 `/api/v1/platform-connections/slack/callback` 등록이 필요합니다. 두 연동을 준비하기 전의 `unconfigured` 값은 상태 검사와 기본 배포 확인용입니다.

Compose는 `WEB_HOST`로부터 `WEB_ORIGIN`, `WEB_REDIRECT_URI`, `PLATFORM_WEB_REDIRECT_URI`를 생성합니다. 웹 호스트를 바꾸면 API를 다시 생성하고, 브라우저에서 로그인 및 쿠키 복구 흐름을 검증합니다.

## 관리 접속과 방화벽

Google Cloud 기본 VPC는 SSH 22번과 RDP 3389번 포트를 인터넷 전체에 허용할 수 있습니다. PICKIP 프로젝트에서는 SSH를 IAP 주소 범위에서만 허용하고, Linux VM에 필요 없는 RDP 규칙을 비활성화했습니다. 새 프로젝트에서 재현할 때는 먼저 IAP 접속을 검증한 후 규칙을 바꿉니다. 아래 `default-allow-*` 규칙은 **default VPC 전체**에 적용되므로, 같은 네트워크에 다른 VM이 있다면 영향 범위를 먼저 확인합니다.

```sh
gcloud compute ssh pickip-api-1 \
  --project=pickip-prod-2026 --zone=asia-northeast3-c \
  --tunnel-through-iap --command='id -un'

gcloud compute firewall-rules update default-allow-ssh \
  --project=pickip-prod-2026 --source-ranges=35.235.240.0/20
gcloud compute firewall-rules update default-allow-rdp \
  --project=pickip-prod-2026 --disabled
```

이후 `gcloud compute ssh`와 `gcloud compute scp`에는 항상 `--tunnel-through-iap`를 사용합니다. SSH 제한 후에도 IAP 접속과 공개 HTTPS 상태 검사가 성공하는지 확인합니다.

## 운영과 이전

- API 로그: `sudo docker compose --env-file deploy/gcp/.env -f deploy/gcp/compose.yaml logs --tail=100 api`
- 갱신: 새 소스를 배치한 후 같은 `up -d --build` 명령을 실행합니다. DB 볼륨은 유지됩니다.
- DB 논리 백업: `sudo docker compose --env-file deploy/gcp/.env -f deploy/gcp/compose.yaml exec -T db pg_dump -U pickip -Fc pickip > pickip-$(date +%F).dump`. 백업 파일은 VM 밖의 별도 저장소에 복사하고 복원 연습을 합니다. VM의 디스크 스냅샷만으로 데이터베이스 백업을 대신하지 않습니다.
- AWS로 이전할 때는 PostgreSQL 덤프를 새 DB에 복원하고, 기존 `PLATFORM_CREDENTIAL_KEY`를 안전하게 옮긴 뒤 OAuth 리다이렉트 URI와 DNS를 새 주소에 맞게 변경합니다. 서비스 정지 시간을 줄이려면 쓰기 중단과 최종 덤프 시점을 정해야 합니다.
