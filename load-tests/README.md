# Load tests

`k6/school-peak.js` replays the whole staff working at once, as in the last days of a
trimester: each virtual user is one account (Director, Secretary, homeroom and technical
teachers) opening the screens they use most, with the same request fan-out as the web
client, and writing scores and attendance.

## Never against production

The journey writes data. Run it against a disposable copy with fictitious data.

## Environment used for the thesis (2026-11-19)

Sized below the production VPS (Hostinger KVM 2: 2 vCPU, 8 GB, shared by web, API, model and
database), so the numbers are conservative:

```sh
# Database: a fictitious seed restored into a throwaway container (1 vCPU, 2 GB)
docker run -d --name ue6-load-db --cpus=1 --memory=2g \
  -e POSTGRES_PASSWORD=loadtest -e POSTGRES_DB=ue_6_de_junio postgres:18
docker cp <seed>.dump ue6-load-db:/tmp/db.dump
docker exec ue6-load-db pg_restore -U postgres -d ue_6_de_junio --no-owner --no-privileges /tmp/db.dump

# API: the production image and profile (1 vCPU, 2 GB), rate limiting as in production
docker build -t ue6-api:loadtest .
docker network create ue6-load && docker network connect ue6-load ue6-load-db
docker run -d --name ue6-load-api --network ue6-load --cpus=1 --memory=2g -p 8190:8090 \
  -v <keys-dir>:/keys:ro \
  -e APP_SECURITY_JWT_PUBLIC_KEY=file:/keys/public.pem \
  -e APP_SECURITY_JWT_PRIVATE_KEY=file:/keys/private.pem \
  -e DB_HOST=ue6-load-db -e DB_USERNAME=postgres -e DB_PASSWORD=loadtest \
  -e MAIL_HOST=127.0.0.1 -e MAIL_PORT=2525 -e MAIL_FROM=no-reply@example.test \
  -e PREDICTION_URL=http://127.0.0.1:9 ue6-api:loadtest
```

## Run

```sh
k6 run --summary-export load-tests/results/summary.json \
  -e BASE_URL=http://localhost:8190/api -e PASSWORD=<seed password> \
  -e YEAR_ID=<id_academic_year of the active year> -e TRIMESTER=3 -e TODAY=<yyyy-mm-dd> \
  load-tests/k6/school-peak.js
```

Profile: ramp to 30 users in 2 min, hold 6 min, ramp down 1 min (`PEAK_VUS`, `HOLD`
override it). Pass criteria: error rate < 1 %, p95 < 2 s. The `rate_limited_429` counter
reports rejections by the rate limiter separately.

All virtual users leave from one IP, as a school behind one NAT address or a reverse proxy
would look to the API.

Not covered: the notifications SSE stream, which k6 cannot open.
