# Putting RouteForge on your GitHub

Recruiters open the repo, look at the README, the commit history and whether CI is green.
A single "initial commit" with 80 files looks generated; a history that grows milestone by
milestone looks like real work, and it is the order you should learn it in anyway.

## 1. Create the empty repo

On github.com: **New repository** → name `routeforge` → Public → do NOT add a README,
.gitignore or license (the project already has them) → Create.

## 2. Push milestone by milestone

Unzip the project, then from inside the `routeforge` folder:

```bash
git init -b main
git config user.name  "Your Name"
git config user.email "you@example.com"        # the email on your GitHub account

# Week 1: foundations + order service
git add settings.gradle.kts build.gradle.kts gradle.properties gradlew gradlew.bat gradle .gitignore \
        common outbox order-service infra/postgres .github docs/design-doc.md
git commit -m "Order service with PostGIS, idempotency keys and transactional outbox"

# Week 2: telemetry + simulator
git add telemetry-service simulator
git commit -m "Telemetry pipeline with Kalman-filtered GPS and Redis GEO; fleet simulator"

# Week 3: optimizer
git add routing-core optimizer-service bench
git commit -m "Route optimizer: greedy baseline, OR-Tools CVRPTW, geohash zone batching"

# Week 4: dispatch + map
git add dispatch-service
git commit -m "Dispatch: driver assignment ILP, re-routing on breakdown, live WebSocket map"

# Weeks 5-6: infra, load and chaos tests, docs
git add .
git commit -m "Docker Compose, load and chaos tests, docs"

git remote add origin https://github.com/<you>/routeforge.git
git push -u origin main
```

(Better still: commit each milestone on the day you finish studying and re-typing it.)

Note: settings.gradle.kts lists every module from the start, so if you want each commit to
build on its own, trim the `include(...)` list in early commits and add modules back later.

## 3. Check CI

GitHub → **Actions** tab: the "CI" workflow runs `./gradlew build` with real Postgres and Kafka
containers. When it is green, add the badge line from the top of README.md.

## 4. Polish

- Add a 60-90 second demo video (screen-record the live map during a breakdown) and link it in
  the README.
- Fill in the Results table with your own measured numbers.
- Pin the repo on your GitHub profile.
