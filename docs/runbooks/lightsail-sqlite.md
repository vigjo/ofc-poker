# Single-server deployment with SQLite

This is independent of the existing ECS/DynamoDB deployment. It starts with an
empty database; it does not migrate DynamoDB rooms. It assumes this server owns
`games.joevig.com`. If another site already uses that hostname, keep its DNS
in place and arrange for that server to proxy `/ofc` instead.

## Setup

1. Create an IPv4 Lightsail Linux instance, attach a static IP, and add a DNS A
   record for `games.joevig.com` at your DNS provider. Allow TCP 80 and 443 in
   the instance firewall; restrict SSH to your address where practical.
   Install Docker and Compose on the VPS.
2. On a build machine with Docker, build for the VPS architecture from the
   repository root. For an x86-64 VPS:

   ```sh
   docker build --platform linux/amd64 -t ofc-backend:local backend
   docker build --platform linux/amd64 -f deploy/vps/Dockerfile.web -t ofc-web:local .
   docker save ofc-backend:local ofc-web:local -o ofc-images.tar
   scp ofc-images.tar user@SERVER:~/
   scp -r deploy/vps user@SERVER:~/ofc
   ```

3. On the VPS, load the images and prepare persistent storage and signing keys:

   ```sh
   docker load -i ~/ofc-images.tar
   cd ~/ofc
   cp .env.example .env
   mkdir -p data keys
   openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out keys/privateKey.pem
   openssl pkey -in keys/privateKey.pem -pubout -out keys/publicKey.pem
   sudo chown -R 1000:1000 data keys
   sudo chmod 700 data keys
   sudo chmod 600 keys/privateKey.pem
   docker compose up -d
   docker compose logs -f
   ```

   Set `OFC_DOMAIN` in `.env` if needed. Caddy obtains and renews HTTPS
   certificates after DNS points to the server. Only Caddy publishes ports;
   the backend trusts its proxy's client IP header for rate limiting, so do
   not expose the backend port publicly.

4. Open `https://games.joevig.com/ofc/`, create and join a room, and check a
   game and reconnect. Restart the backend and verify that the room survives.
   Monitor memory and disk; the 512 MB plan has not yet been capacity-tested.

## Updates and recovery

Build and transfer both images again, load them, then run
`docker compose up -d --force-recreate`. Keep the data directory and signing
keys: changing the keys invalidates existing seat tokens. The database persists
across container restarts and updates, not VPS deletion or disk failure.

For a consistent backup, use SQLite's online backup command against the live
database, or stop the backend before copying the data directory; copy the
backup and signing keys to a secure location off the VPS. SQLite WAL files can
contain committed data, so do not copy only the main database file while the
server is running. Backups are not configured automatically by this setup.

Expired rooms are cleaned opportunistically during later writes. SQLite is
single-host storage and is not suitable for multiple backend servers sharing
the file. The old AWS deployment continues to select DynamoDB by default.
