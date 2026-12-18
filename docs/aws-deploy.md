# Deploying to AWS for (almost) nothing

The production-style version of RouteForge would use MSK (Kafka), RDS (Postgres) and
ElastiCache (Redis). Those are great but cost money every hour. For a portfolio project we run
the **same Docker Compose stack on one EC2 instance**, which the free plan's credits cover.
Say exactly this in interviews: "I chose a single instance for cost; here is how I'd split it
for production" (see design-doc section 8). That is a Frugality answer, not a weakness.

> Facts below were checked in December 2026. AWS changes its free offers, so re-check
> https://aws.amazon.com/free/ and the EC2 free-tier page before you start.
> New accounts (since July 2025) get up to $200 in credits and a 6-month free plan, and EC2
> lists `m7i-flex.large` (2 vCPU, 8 GB RAM) among free-tier-eligible types:
> https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-free-tier-usage.html

## Step 0: billing alarm FIRST (5 minutes, do not skip)

1. AWS console → **Billing and Cost Management → Budgets → Create budget**.
2. Choose the **Zero spend budget** template (emails you the moment anything costs money),
   and also a **Monthly cost budget** of $5 with an alert at 80%.
3. Use the email you actually read.

## Step 1: launch the instance

1. Region: **Asia Pacific (Mumbai) ap-south-1** (closest to Bengaluru).
2. EC2 → Launch instance:
   - AMI: **Ubuntu Server 24.04 LTS**
   - Type: **m7i-flex.large** (8 GB RAM; check it shows "Free tier eligible")
   - Key pair: create one, download the `.pem` file
   - Storage: 30 GB gp3
   - Security group: allow SSH (22) **from My IP only**, and TCP 8084 (map) from My IP.
     Do not open 5432, 6379 or 9092 to the internet.
3. Launch, then copy the instance's public IPv4 address.

## Step 2: install Docker and start RouteForge

```bash
ssh -i routeforge.pem ubuntu@<PUBLIC_IP>

# Docker Engine + compose plugin (official convenience script)
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker ubuntu && exit       # log out and back in so the group applies
ssh -i routeforge.pem ubuntu@<PUBLIC_IP>

git clone https://github.com/<you>/routeforge.git && cd routeforge
sudo apt-get install -y openjdk-21-jdk-headless      # for the simulator and benchmarks
KAFKA_PUBLIC_HOST=localhost docker compose up -d --build
docker compose ps                                     # all services "running" / "healthy"
```

Open `http://<PUBLIC_IP>:8084` from your laptop, then start load on the instance:

```bash
./gradlew :simulator:run --args="--drivers 100 --orders-per-min 60"
```

Monitoring: `docker compose --profile monitoring up -d`, then reach Grafana through an SSH
tunnel instead of opening another port: `ssh -i routeforge.pem -L 3000:localhost:3000 ubuntu@<PUBLIC_IP>`
and browse to http://localhost:3000.

## Step 3: measure

Run the commands in [measuring.md](measuring.md) on the instance and write the results, with
"m7i-flex.large" as the machine, into results.md.

## Step 4: stop paying when you are not testing

```bash
docker compose down            # keeps data volumes
```
Then in the console: **Instance state → Stop**. A stopped instance costs nothing for compute
(the disk still counts against credits, a few cents a day). When the project is done:
**Terminate** the instance and delete any snapshots and Elastic IPs.

## Optional: the "real AWS services" upgrade (costs money)

If you have credits left and want the resume line to say RDS: create an RDS PostgreSQL
`db.t4g.micro` (free-tier eligible), enable the PostGIS extension, and point `DB_URL` for the
three services at it. Delete it when done.
