# OFC on Lightsail

GitHub Actions builds two Linux amd64 images from a single commit. It tests
them together behind Caddy with disposable SQLite storage and signing keys.
Passing pushes to `main` publish an artifact for the Lightsail timer. Pull
requests run the same tests. The web image serves the WebAssembly solver.

On the host, run `sudo games-deploy status ofc` to see the active and previous
release, and `sudo journalctl -u games-deploy.service` for deployment logs.
The host takes an online SQLite backup before replacing any OFC containers.
The database in `/home/ubuntu/ofc/data` and the signing keys in
`/home/ubuntu/ofc/keys` are mounted into the backend. Replacing the keys
invalidates existing seat tokens.

Use `sudo games-deploy pause ofc` before maintenance. Use
`sudo games-deploy rollback ofc` to restore the previous verified images and
pause automatic updates. Use `sudo games-deploy retry ofc` to retry a failed
deployment after investigating it, and `sudo games-deploy resume ofc` when ready
to pick up new releases. An automatic rollback restores images while keeping
the current database. Coordinate any incompatible SQLite or room snapshot
changes as a separate migration.

If the database must be restored, stop the backend, preserve the current
database and its WAL/SHM files for recovery, then restore a checked online backup
under the original ownership and permissions. Start the backend with the same
signing keys and verify an existing room can reconnect.
