# Local defense bundle

An offline copy of the whole system (db, api, ia, web, plus Mailpit) for one laptop
where the browser runs on the same machine as Docker. The target only runs
`docker load` and `docker compose up`: nothing is built or pulled there.

| Piece | Where |
|---|---|
| Compose file | `compose.bundle.yaml` (shipped as `compose.yaml` in the bundle) |
| Rebuild script | `docker/bundle/build-bundle.sh <bundle-dir>` |
| Bundle (not in Git) | `../ue6-bundle-defensa/` — images, secrets, model, seed, `LEEME.md` |

## Why a standalone compose file

`compose.yaml` builds from sibling repositories that the target does not have. An
override would need `!reset` on every `build:` and would still demand the `:?` variables
of the base file. `compose.bundle.yaml` names only loaded images, with `pull_policy: never`,
relative paths for secrets/model/seed, and fixed values for the single-origin setup.

## Fixed choices

- Origin `http://localhost:8080`: baked into the web image (`VITE_API_URL`) and repeated in
  `CORS_ORIGINS` and `FRONTEND_RESET_URL`. Change the three together and rebuild web.
- Mail goes to Mailpit (`mailpit:1025`, UI on `127.0.0.1:8025`). The API's SMTP
  defaults require STARTTLS and login; the compose file turns both off for Mailpit only.
- Memory caps: db 1 GiB, api 1.5 GiB (`-XX:MaxRAMPercentage=75`), ia 2.5 GiB, web and
  Mailpit 128 MiB each. Smoke run 2026-11-28: api ~600 MiB, ia ~400 MiB, db ~150 MiB
  after a login and a 3951-row sweep.
- `UE6_DATABASE_MODE=restore`: the first start creates an empty database and the seed is
  loaded with the existing `restore.sh`; later starts ignore the variable.

## Rebuild the bundle

Commit first: the script builds every image from `git archive HEAD` with LF endings,
so uncommitted changes are not included.

```sh
docker/bundle/build-bundle.sh ../ue6-bundle-defensa
```

It builds `ue6/{db,api,ia,web}:defense-2026-11`, pulls `axllent/mailpit:v1.27.10`, writes
one amd64 tar per image, copies the compose file and `models/tfdf_riesgo`, and generates
secrets only when `secrets/` is empty (three `openssl rand -hex` values and a 3072-bit RSA
pair). Production secrets are never copied. Keeping the secrets across rebuilds matters:
a database volume created with one password does not accept another.

## Seed dump (manual)

The seed is a custom-format dump (`pg_dump -Fc`, PostgreSQL 18) of fictitious data only.
The 2026-11-28 seed was rebuilt in a throwaway `postgres:18` container: restore
`Respaldos/ue_6_de_junio_2026-11-05_antes_de_completar_seed.dump`, run
`seed_local/03_free_courses_1a_2a_3a.sql` and `04_pdc_progress_notifications.sql`, set the
API-bootstrapped `direccion@ue6dejunio.bo` to the seed password, then
`pg_dump -Fc -f ue6-demo.dump`. It holds no imported student, so no real name can travel.
Never dump a database that holds real school data into the bundle.

## Verify

From the bundle folder, with a throwaway project name:

```sh
COMPOSE_PROJECT_NAME=ue6smoke docker compose up -d db
docker compose -p ue6smoke exec -e RESTORE_CONFIRM=EMPTY_TARGET_APPS_STOPPED db /opt/ue6/restore.sh /seed/ue6-demo.dump
COMPOSE_PROJECT_NAME=ue6smoke docker compose up -d
curl http://localhost:8080/healthz
COMPOSE_PROJECT_NAME=ue6smoke docker compose down -v
```

Still unproven: the IA image on a CPU without AVX2 (target i5 3rd gen). TensorFlow's
binaries log "compiled without AVX2", which suggests AVX is enough; only a run on the
target proves it.
