# Private apps

A second catalogue on your own server. The server refuses everything without the access code, and nothing in it goes on GitHub. In the store, staff enter the code once under **Settings → Private apps**.

Only add apps whose terms let you install them on these tablets.

## Set up the server

You need a server with Docker, and a (sub)domain pointing at it.

1. Make a long access code, then its hash:
   ```
   openssl rand -hex 8
   docker run --rm -it caddy:2 caddy hash-password
   ```
2. Create `private/.env` (git ignores it):
   ```
   PRIVATE_HOST=apps.example.com
   ACCESS_CODE_HASH=$2a$14$...
   ```
3. Build the catalogue (below), then `cd private && docker compose up -d`.
4. Put `https://<host>/fdroid/repo` as the `address` in `client/app/src/main/assets/private_repo.json` and push. The store shows **Private apps** from its next version.

### If the server already runs Caddy

Skip `compose.yml`. Clone this repository on the server, still create `private/.env` (step 2) and build the catalogue, then add this to the Caddyfile and reload:

```
apps.example.com {
	handle /fdroid/* {
		root * /path/to/GHTAppsAndroid/private/www
		basic_auth {
			tablet <hash from: caddy hash-password>
		}
		header X-Robots-Tag noindex
		file_server
	}
}
```

Check it: `curl -I https://apps.example.com/fdroid/repo/entry.jar` must say **401**, and **200** with `-u tablet:<code>`. Don't keep a copy of the APKs in any public folder.

Any other web server works too: static files at `/fdroid/repo/`, HTTPS, Basic Auth with the user name `tablet`, and no redirects.

## Add or update an app

1. Put the APK, unmodified, in `private/apps/`. Newest version wins, and old ones can stay. It must be one complete `.apk`: split APKs (`.apks`, `.xapk`) don't work.
2. Rebuild:
   ```
   pip install fdroidserver
   export ANDROID_HOME=...                 # with build-tools installed
   export GHT_KEYSTORE_FILE=.../private.p12
   export GHT_KEYSTORE_PASSWORD=...
   private/build.sh
   ```

The first time an app is added, its signing key is remembered in `private/apps/signers.json`. A later APK signed by anyone else is refused. Check that first signer yourself.

Use the **private** signing key here, not the public store's. The store only trusts the private catalogue if it is signed with it.

## Change the code

Change the hash in `.env`, run `docker compose up -d --force-recreate`, and enter the new code on each tablet.
