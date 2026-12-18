-- Runs once, the first time the Postgres container starts with an empty volume.
-- One database per service: each service owns its data and nobody reads another's tables.
-- (In production these could be separate RDS instances; locally one server is enough.)
CREATE DATABASE orders;
CREATE DATABASE telemetry;
CREATE DATABASE dispatch;
