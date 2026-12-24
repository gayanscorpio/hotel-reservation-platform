# Hotel Reservation Platform: deployment guide (run it locally first)

This one file has everything for building and running the platform with Docker, starting on your own computer.
Kubernetes (later) is the last section.

Contents
1. What you get
2. What you need
3. One-time setup
4. Check your code first
5. Build the images
6. Start the platform
7. Check that it works
8. Daily commands
9. Databases
10. Troubleshooting
11. Push images to Docker Hub
12. Run from Docker Hub images
13. Kubernetes (later)

---

## 1. What you get

Running `docker compose up` starts these containers on your computer:

| Container | What it is | Port on your computer |
|---|---|---|
| `mysql` | One MySQL server with 5 databases (auth, hotel, booking, payment, notification) | 3306 |
| `redis` | Cache for hotel search | 6379 |
| `kafka` | Message broker | 9094 |
| `mailpit` | Fake mailbox: emails land here, none leave your computer | 8025 (inbox), 1025 |
| `config-server` | Central configuration | 8888 |
| `discovery-server` | Eureka: the services' phone book | 8761 |
| `auth-service` | Sign-in, tokens | 9000 |
| `hotel-service` | Hotels, rooms, holds | 9100 |
| `booking-service` | Bookings | 9200 |
| `payment-service` | Payments (not written yet, skipped) | 9300 |
| `notification-service` | Confirmation emails (not written yet, skipped) | 9400 |
| `api-gateway` | Single entry for all API calls | 8080 |
| `hotel-ui` | The website | 3000 |

Files in this package:

```
HotelReservationPlatform/
  docker-compose.yml          runs everything
  .env.example                passwords (copy to .env)
  .dockerignore               keeps junk and secrets out of images
  README-DEPLOY.md            this file
  <service>/Dockerfile        one per service (commented line by line)
  hotel-ui/Dockerfile, nginx.conf
  infra/mysql/init/           creates the 5 databases on the first start
  infra/scripts/              db-backup.sh, db-restore.sh
  k8s/                        Kubernetes files (section 13)
```

---

## 2. What you need

1. **Docker Desktop** (Mac: Apple Silicon or Intel version). Install from docker.com, then open it and wait until it says "Engine running".
2. **Memory for Docker:** Docker Desktop → Settings → Resources → Memory: set **8 GB** (minimum 6 GB). Six Java services plus MySQL and Kafka need it.
3. **Free ports** on your computer: 3000, 3306, 6379, 8025, 8080, 8761, 8888, 9000, 9100, 9200, 9094. If you run any service from your IDE, **stop it first**, or Docker will say the port is already in use.
4. You do **not** need Java or Maven on your computer for Docker. The image build does it.

Check Docker works:

```bash
docker --version
docker compose version
docker ps          # must print a table header, not "Cannot connect to the Docker daemon"
```

If you get "Cannot connect to the Docker daemon", Docker Desktop is not running: `open -a Docker`, wait a minute, try again.

---

## 3. One-time setup

All commands run in the repository root, `~/HotelReservationPlatform`.

**3.1 Unzip the deployment package into the root** (it adds files; it replaces `hotel-ui/Dockerfile` and `hotel-ui/nginx.conf`).

**3.2 Make sure these folders are all inside `HotelReservationPlatform/`:**

```
platform-common  config-server  discovery-server  api-gateway  auth-service  hotel-service  booking-service  hotel-ui
```

`auth-service` is probably still in the old shop folder (`ProductCatalogOKTAGateway`). Copy it here:

```bash
cp -R ~/ProductCatalogOKTAGateway/auth-service ~/HotelReservationPlatform/auth-service
```

(Only if that is the hotel auth-service. Check that its `SecurityConfig` has `/auth/login` and `/auth/jwks`.)

**3.3 Create your `.env` file** (passwords for local use):

```bash
cp .env.example .env
```

Open `.env` and change the passwords if you like. For local testing the defaults work. `.env` must never be committed to Git (your `.gitignore` already lists it).

---

## 4. Check your code first

Most failures come from these. Check them once before the first build.

1. **Actuator in every service's `pom.xml`:** `spring-boot-starter-actuator`. The container health check calls `/actuator/health`, and it must work **without a token**. Otherwise the container stays "unhealthy" and the next services never start.
2. **Ports:** the images use config 8888, eureka 8761, gateway 8080, auth 9000, hotel 9100, booking 9200, payment 9300, notification 9400. This is set by `SERVER_PORT` in each Dockerfile, so it overrides `server.port` in your yml. If your services use other ports, change them in that service's Dockerfile (`ENV SERVER_PORT`, `EXPOSE`) and in `docker-compose.yml`.
3. **Component scan:** each service's main class needs `scanBasePackages = {"com.<yourservice>", "com.hotel.common"}`, so the shared outbox and security classes are found.
4. **MySQL driver and Flyway in every database service:** `mysql-connector-j` (runtime) and `flyway-mysql`.
5. **JWKS property name:** the compose file sets Spring's standard `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI`. If your yml or `platform-common` uses a different key for the public-key address, rename it in `docker-compose.yml` (block `x-jwt-env`).
6. **Pom versions:** all services on the same Spring Boot version (you use 4.2.0 in hotel-service). The `platform-common` pom must be buildable on its own.
7. **Config server content:** if your config-server serves files from a folder, see the TODO in `docker-compose.yml` under `config-server`.

---

## 5. Build the images

Every build runs from the repository root. The first build is slow (Maven downloads libraries), later builds reuse the cache.

### 5.1 Build everything at once (normal way)

```bash
docker compose build
```

This builds config-server, discovery-server, auth-service, hotel-service, booking-service, api-gateway and hotel-ui. Payment and notification are skipped until they exist (they are in the `later` profile). To include them:

```bash
docker compose --profile later build
```

### 5.2 Build one service

```bash
docker compose build auth-service
docker compose build hotel-service
docker compose build booking-service
docker compose build api-gateway
docker compose build config-server
docker compose build discovery-server
docker compose build hotel-ui
docker compose build payment-service        # needs: --profile later
docker compose build notification-service   # needs: --profile later
```

### 5.3 Build one service with plain `docker build` (same result, no Compose)

```bash
docker build -f config-server/Dockerfile       -t hotel-platform/config-server:1.0.0 .
docker build -f discovery-server/Dockerfile    -t hotel-platform/discovery-server:1.0.0 .
docker build -f auth-service/Dockerfile        -t hotel-platform/auth-service:1.0.0 .
docker build -f hotel-service/Dockerfile       -t hotel-platform/hotel-service:1.0.0 .
docker build -f booking-service/Dockerfile     -t hotel-platform/booking-service:1.0.0 .
docker build -f payment-service/Dockerfile     -t hotel-platform/payment-service:1.0.0 .
docker build -f notification-service/Dockerfile -t hotel-platform/notification-service:1.0.0 .
docker build -f api-gateway/Dockerfile         -t hotel-platform/api-gateway:1.0.0 .
docker build -t hotel-platform/hotel-ui:1.0.0 hotel-ui        # the UI builds from its own folder
```

Note the final `.` on the Java services: it is the build context (the repository root), needed because they also build `platform-common`. The UI is the exception.

### 5.4 Rebuild after you changed code, or after a failed build

```bash
docker compose build --no-cache auth-service     # ignore all caches for this service
docker compose up -d --build auth-service        # rebuild and restart just this one
```

### 5.5 See the images

```bash
docker images | grep -E "hotel-platform|gayanscorpio"
```

---

## 6. Start the platform

```bash
docker compose up -d
```

(`-d` = in the background. Add `--build` to build first.) The order is enforced with health checks:
MySQL, Redis, Kafka → config-server → discovery-server → auth-service → hotel-service, booking-service → api-gateway → hotel-ui.

The first start takes **3–5 minutes**, because every Spring Boot service needs about a minute and they start in sequence.

Watch it come up:

```bash
docker compose ps
```

Wait until the STATUS of every service says `healthy`. If you see `starting`, wait. `unhealthy` means look at the logs (section 10).

Other start variations:

```bash
docker compose up -d mysql redis kafka mailpit      # only the infrastructure (run services from your IDE)
docker compose up -d auth-service                   # one service, plus whatever it depends on
docker compose --profile later up -d --build        # everything, including payment and notification
```

---

## 7. Check that it works

**Health of each service** (each should answer `{"status":"UP"}`):

```bash
curl -s http://localhost:8888/actuator/health    # config-server
curl -s http://localhost:8761/actuator/health    # discovery-server
curl -s http://localhost:9000/actuator/health    # auth-service
curl -s http://localhost:9100/actuator/health    # hotel-service
curl -s http://localhost:9200/actuator/health    # booking-service
curl -s http://localhost:8080/actuator/health    # api-gateway
```

**Auth service public key** (shows a JSON list of keys):

```bash
curl -s http://localhost:9000/auth/jwks
```

**In the browser:**

| URL | What you should see |
|---|---|
| http://localhost:3000 | The hotel website |
| http://localhost:8761 | Eureka dashboard: AUTH-SERVICE, HOTEL-SERVICE, BOOKING-SERVICE, API-GATEWAY listed as UP |
| http://localhost:8025 | Mailpit inbox (confirmation emails will appear here once notification-service exists) |

Note: the website's pages for booking and payment will not show correct data until the UI is updated to your real DTO names (a separate task).

---

## 8. Daily commands

```bash
docker compose ps                         # what is running and healthy
docker compose logs -f auth-service       # follow one service's log (Ctrl+C to stop following)
docker compose logs --tail 100 booking-service
docker compose restart hotel-service      # restart without rebuilding
docker compose up -d --build hotel-service   # you changed hotel-service code: rebuild + restart just it
docker compose stop                       # stop everything (data kept)
docker compose start                      # start again
docker compose down                       # stop and remove containers (data kept in volumes)
docker compose down -v                    # ALSO delete all data (databases, Kafka, Redis). Full reset.
docker stats                              # live CPU and memory per container
docker compose exec auth-service sh       # open a shell inside a running container
```

---

## 9. Databases

One MySQL container, five databases: `auth_db`, `hotel_db`, `booking_db`, `payment_db`, `notification_db`. Each service has its own limited user. The databases and users are created automatically the first time MySQL starts with an empty volume.

**Open a MySQL prompt:**

```bash
docker compose exec mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'
```

Useful inside it: `SHOW DATABASES;`, `USE booking_db;`, `SHOW TABLES;`, `SELECT * FROM flyway_schema_history;`

**From a database tool (DBeaver, etc.):** host `localhost`, port `3306`, user `root`, password = `MYSQL_ROOT_PASSWORD` from `.env`.

**Schema changes (Flyway):** each service applies its own `db/migration/V*.sql` files when it starts. Never edit a migration that has already run. Add a new `V<next>__description.sql`, then rebuild that service.

**Reset ONE database** (for example after a failed migration), keeping the others:

```bash
docker compose stop booking-service
docker compose exec mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "DROP DATABASE booking_db; CREATE DATABASE booking_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"'
docker compose start booking-service
```

(The service's database user keeps its rights; Flyway recreates the tables on start.)

**Reset everything:** `docker compose down -v` and then `docker compose up -d`.

**Backup all five databases** into `./backups/`:

```bash
./infra/scripts/db-backup.sh
```

**Restore a backup** (this overwrites data; stop the services that use the databases first):

```bash
docker compose stop auth-service hotel-service booking-service
./infra/scripts/db-restore.sh ./backups/hotel-platform-2026-12-23-101500.sql.gz
docker compose start auth-service hotel-service booking-service
```

If the scripts say "permission denied": `chmod +x infra/scripts/*.sh`.

---

## 10. Troubleshooting

First, always look at the log of the failing service:

```bash
docker compose ps
docker compose logs --tail 150 <service-name>
```

| What you see | Cause and fix |
|---|---|
| `Cannot connect to the Docker daemon` | Docker Desktop is not running. `open -a Docker`, wait, retry. |
| Build: `Could not find artifact com.hotel.common:platform-common` | `platform-common/` is not in the repo root, or you ran the build from inside a service folder. Run from the root. |
| Build: `no such file or directory` for `<service>/pom.xml` | That folder is not in the repository (auth-service, or payment/notification not written). |
| Container `unhealthy`, log looks fine | `/actuator/health` needs a token, or actuator is missing from the pom. Allow `/actuator/health/**` in the service's security config and add `spring-boot-starter-actuator`. |
| `Failed to load driver class com.mysql.cj.jdbc.Driver` | Add `mysql-connector-j` (runtime) to that service's pom, then `docker compose build --no-cache <service>`. |
| `required a bean of type ...OutboxRepository` | The main class needs `scanBasePackages = {"com.<service>", "com.hotel.common"}`. |
| `required a bean of type 'RestClient$Builder'` | Add the `@LoadBalanced RestClient.Builder` configuration class (and the Eureka client starter). |
| `bean 'jwtDecoder' ... already been defined` | Two auth configs in auth-service. Delete the old `AuthServerConfig.java` and the authorization-server starter. |
| Flyway: `Unknown column` or `Migration ... failed` | A migration does not match your table. Reset that database (section 9), fix the SQL, rebuild. |
| `Bind for 0.0.0.0:9000 failed: port is already allocated` | Something else uses the port (often the same service running in your IDE). Stop it, or change the left number in `ports:` in `docker-compose.yml`. |
| A service is missing from Eureka | Check its log for `Cannot execute request on any known server`. Its `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` must be `http://discovery-server:8761/eureka`, and it needs the Eureka client starter. |
| Services answer 401 to each other | The public-key address (JWKS) is wrong or auth-service is not up. Check section 4, item 5, and `curl http://localhost:9000/auth/jwks`. |
| Kafka: `Connection to node -1 could not be established` | Inside Docker use `kafka:9092` (already set). From an app on your Mac (outside Docker) use `localhost:9094`. |
| Mac is slow or containers get killed (`Exited (137)`) | Out of memory. Raise Docker Desktop memory (section 2) or start fewer services. |
| Website loads, API calls fail with 502 | The gateway is not healthy yet. `docker compose ps`, `docker compose logs api-gateway`. |
| Changed code but nothing changed | You must rebuild: `docker compose up -d --build <service>`. |
| `exec format error` on a cloud server | The image was built for your Mac's chip. Build for both: section 11, multi-platform. |

---

## 11. Push images to Docker Hub

Your account: **gayanscorpio**. The images become `gayanscorpio/<service>:1.0.0`.

**11.1 Log in** (use an access token as the password: Docker Hub → Account settings → Personal access tokens, "Read & Write"):

```bash
docker login -u gayanscorpio
```

**11.2 Build with your account name and push, using Compose** (simplest, all services):

```bash
REGISTRY=gayanscorpio docker compose build
REGISTRY=gayanscorpio docker compose push
```

Add `--profile later` to both when payment and notification exist. To use another version number: `TAG=1.0.1 REGISTRY=gayanscorpio docker compose build`.

(You can also put `REGISTRY=gayanscorpio` and `TAG=1.0.0` in `.env`, then you can leave them off the command line.)

**11.3 Push one service by hand:**

```bash
docker build -f auth-service/Dockerfile -t gayanscorpio/auth-service:1.0.0 -t gayanscorpio/auth-service:latest .
docker push gayanscorpio/auth-service:1.0.0
docker push gayanscorpio/auth-service:latest
```

**11.4 Tag and push images you already built locally:**

```bash
for s in config-server discovery-server auth-service hotel-service booking-service api-gateway hotel-ui; do
  docker tag  hotel-platform/$s:1.0.0 gayanscorpio/$s:1.0.0
  docker push gayanscorpio/$s:1.0.0
done
```

**11.5 Images that also run on cloud servers or Kubernetes (amd64) when you build on an Apple Silicon Mac:**

```bash
docker buildx create --use --name multi 2>/dev/null || docker buildx use multi
for s in config-server discovery-server auth-service hotel-service booking-service api-gateway; do
  docker buildx build --platform linux/amd64,linux/arm64 -f $s/Dockerfile \
    -t gayanscorpio/$s:1.0.0 --push .
done
docker buildx build --platform linux/amd64,linux/arm64 -t gayanscorpio/hotel-ui:1.0.0 --push hotel-ui
```

Notes:
- New repositories on Docker Hub are **public** by default (a free account has one private repository). Never put passwords in a jar or image; secrets come from `.env` or Kubernetes Secrets at run time.
- Check on https://hub.docker.com/repositories/gayanscorpio that each repository shows the `1.0.0` tag.

---

## 12. Run from Docker Hub images (another computer)

On a computer that only has Docker, the compose file, `.env` and `infra/` folder, no source code:

```bash
cp .env.example .env                 # set REGISTRY=gayanscorpio and TAG=1.0.0 in it
docker compose pull                  # download the images
docker compose up -d --no-build
```

Public images need no login. For private repositories run `docker login -u gayanscorpio` first.

---

## 13. Kubernetes (later)

The `k8s/` folder has manifests for every service, with autoscaling, MySQL, Kafka, Redis, an ingress, and a nightly database backup. Every file has comments.

Requirements: a cluster (Docker Desktop's Kubernetes, kind, minikube, or a cloud cluster), `kubectl`, an ingress controller (ingress-nginx), and **metrics-server** (autoscaling needs it).

```bash
# 1. Namespace and secrets (never commit real passwords)
kubectl apply -f k8s/00-namespace.yaml
kubectl -n hotel-platform create secret generic platform-secrets \
  --from-literal=MYSQL_ROOT_PASSWORD='...' --from-literal=AUTH_DB_PASSWORD='...' \
  --from-literal=HOTEL_DB_PASSWORD='...'   --from-literal=BOOKING_DB_PASSWORD='...' \
  --from-literal=PAYMENT_DB_PASSWORD='...' --from-literal=NOTIFICATION_DB_PASSWORD='...' \
  --from-literal=BOOKING_CLIENT_SECRET='...' --from-literal=PAYMENT_CLIENT_SECRET='...' \
  --from-literal=NOTIFICATION_CLIENT_SECRET='...'

# 2. Images: push them (section 11), then in k8s/kustomization.yaml set for each image
#    newName: gayanscorpio/<service>   newTag: "1.0.0"
#    (local kind cluster instead: kind load docker-image hotel-platform/<service>:1.0.0)

# 3. Deploy and watch
kubectl apply -k k8s/
kubectl -n hotel-platform get pods -w
kubectl -n hotel-platform get hpa          # autoscalers
```

Open the site: `kubectl -n hotel-platform port-forward svc/hotel-ui 3000:8080`, then http://localhost:3000.

Autoscaling (needs metrics-server): hotel-ui 2–6, api-gateway 2–6, hotel-service 2–8, booking-service 2–6, payment-service 2–4, notification-service 1–3, all at 70% CPU. **auth-service is not autoscaled yet:** if its signing key is created at startup, extra copies would sign with different keys and tokens would be rejected. Load one fixed key from a Secret first, then enable the commented autoscaler in `k8s/32-auth-service.yaml`.

Production notes: use a managed MySQL instead of the MySQL pod, a managed Kafka, real SMTP instead of Mailpit, HTTPS on the ingress, and secrets from a secret manager.

---

### What was and was not tested

The compose file passes `docker compose config`, and the YAML and shell files parse. The images were **not** built and the platform was **not** started in the environment where these files were written (no Docker engine there). Expect small fixes on your first run (ports, property names, health checks). Paste the log of anything that fails.
