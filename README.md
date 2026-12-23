# CoolBot

CoolBot runs a Discord community from a single Java process on Windows. It handles Discord commands, voice, tickets, giveaways, rosters and automated workflows. The same process serves the REST API and live events for the [CoolBot dashboard](https://github.com/coolbot-dev/CoolBot-Dashboard-Public).

**[Install on Windows](#install-on-windows)** · [Cloudflare Tunnel](#6-create-a-cloudflare-tunnel) · [Verify the installation](#verify-the-installation) · [Troubleshooting](#troubleshooting) · [Development](#development)

## How the pieces fit

Start here for a fresh installation. Once the public health check passes, deploy the dashboard to Vercel. Replace the example domains throughout both guides.

| Address | Destination | Purpose |
| --- | --- | --- |
| `bot.example.com` | Vercel | Dashboard and Discord sign-in |
| `api.example.com` | Cloudflare Tunnel → CoolBot on port 4567 | REST and WebSocket traffic |
| `cdn.example.com` | Cloudflare Tunnel → Caddy on port 8082 | Generated images and other public files |

One Windows service, `cloudflared`, opens an outbound tunnel to Cloudflare. Vercel calls the API over HTTPS and browsers receive live updates over `wss://api.example.com/ws/dashboard`. Both use the same tunnel route. Caddy serves only the public assets on the Windows loopback interface.

Use first-level hostnames like `api.example.com` and `cdn.example.com` for [Universal SSL coverage](https://developers.cloudflare.com/ssl/edge-certificates/universal-ssl/limitations/). If you follow the dashboard guide, substitute these hostnames for its nested examples in all API and WebSocket URLs.

## Install on Windows

Use an always-on Windows machine with **Java 25**, [Caddy](https://caddyserver.com/download) on your PATH and a domain active in Cloudflare DNS. CoolBot's audio libraries use Windows native code. The commands below use PowerShell.

### 1. Prepare Discord and MongoDB

1. Create an application in the [Discord Developer Portal](https://discord.com/developers/applications). On the **Bot** page, enable **Presence Intent**, **Server Members Intent** and **Message Content Intent**. CoolBot requests all three when connecting.
2. Save the bot token for this host. Keep the application's client ID and OAuth2 client secret for the dashboard. Under **Installation**, configure a guild install with `bot` and `applications.commands`, choose permissions for the features you use and install it in a test server.
3. Copy your Discord **user ID** for `ownerID`. Enable Developer Mode in Discord's Advanced settings to access **Copy User ID**.
4. Create a [MongoDB Atlas cluster and database user](https://www.mongodb.com/docs/atlas/connect-to-cluster/). Allow the Windows host's outbound IP in Atlas. Give the bot access to `Production` for server data and `dashboard-Production` for Discord account lookup. Copy the driver connection string with the database credentials filled in.

### 2. Get the JAR

If you have a release JAR, save it as `C:\CoolBot\CoolBot.jar` and skip the build. To build from source, install Git and a **JDK 25**. The Gradle wrapper is included.

```powershell
git clone https://github.com/coolbot-dev/CoolBot-Public.git
Set-Location CoolBot-Public
java -version
.\gradlew.bat clean jar
```

After a successful build, copy the versioned JAR into a separate runtime folder.

```powershell
New-Item -ItemType Directory -Force C:\CoolBot
Copy-Item .\build\libs\CoolBot2-*.jar C:\CoolBot\CoolBot.jar
```

### 3. Generate and edit the configuration

Run this under the Windows account that will run CoolBot every day.

```powershell
Set-Location C:\CoolBot
New-Item -ItemType Directory -Force .\data
java -jar .\CoolBot.jar --nogui
```

The first launch writes a JSON file with Discord login disabled. Stop the process with **Ctrl+C** once the file exists. Open it with the following command.

```powershell
notepad "$HOME\Documents\CoolBot2\coolbot.cfg"
```

**Edit the matching fields in the generated file.** Keep the other fields, especially the two randomly generated values `APIBearerToken` and `JWTSecret`. Replace the sample domains, Discord values and Atlas credentials below. The example uses one Atlas cluster for both databases.

```json
{
  "directory": "C:\\CoolBot\\data",
  "token": "DISCORD_BOT_TOKEN",
  "ownerID": "YOUR_DISCORD_USER_ID",
  "databaseURL": "mongodb+srv://USER:PASSWORD@CLUSTER.mongodb.net/",
  "databaseName": "Production",
  "dashMongoURI": "mongodb+srv://USER:PASSWORD@CLUSTER.mongodb.net/",
  "connect": true,
  "isPublicOnInternet": true,
  "apiURL": "https://api.example.com",
  "dashboardURL": "https://bot.example.com",
  "cdnURL": "https://cdn.example.com/coolbot/assets",
  "websocketAllowedOrigins": ["https://bot.example.com"]
}
```

Changing `directory` moves the data location. The configuration stays in the Windows account's Documents folder. Restrict access to the configuration and its backups. They contain credentials.

### 4. Start the bot and check it locally

```powershell
Set-Location C:\CoolBot
java -jar .\CoolBot.jar --nogui
```

Wait for Discord to show the bot online. CoolBot starts its API after Discord reports ready when `isPublicOnInternet` is enabled. In a second PowerShell window, run the local check.

```powershell
Invoke-RestMethod http://127.0.0.1:4567/api/health
```

Look for `healthy` in both `status` and `database` before setting up public traffic.

### 5. Serve public assets locally

Save the following as `C:\CoolBot\Caddyfile` without a `.txt` extension. Caddy listens only on this computer. It removes the URL prefix before looking up files, so `/coolbot/assets/spotify/cover.png` maps to `C:\CoolBot\data\Assets\spotify\cover.png`.

```caddyfile
:8082 {
    bind 127.0.0.1
    handle_path /coolbot/assets/* {
        root * C:/CoolBot/data/Assets
        file_server
    }
    handle {
        respond 404
    }
}
```

Keep the document root scoped to `Assets`. If you changed `directory`, adjust the root to match. Start Caddy in a separate PowerShell window.

```powershell
Set-Location C:\CoolBot
caddy validate --config .\Caddyfile
caddy run --config .\Caddyfile
```

Leave Java and Caddy running. In another window, create a temporary public file and check that Caddy returns `ok`.

```powershell
Set-Content -LiteralPath C:\CoolBot\data\Assets\coolbot-tunnel-check.txt -Value 'ok' -Encoding ascii
Invoke-RestMethod http://127.0.0.1:8082/coolbot/assets/coolbot-tunnel-check.txt
```

### 6. Create a Cloudflare Tunnel

Use one [remotely managed tunnel](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/get-started/create-remote-tunnel/) for both hostnames. Cloudflare manages the routes and public HTTPS certificates. No router port forwarding or inbound firewall rules are needed. Keep ports 4567 and 8082 private.

If this machine already runs a `cloudflared` service for a tunnel you manage, skip to step 7 and use that tunnel.

1. In the [Cloudflare dashboard](https://dash.cloudflare.com/), open **Networking → Tunnels → Create a tunnel**. Name it `coolbot-windows`.
2. Choose **Windows** and the architecture of your host. Follow the displayed download instructions for `cloudflared`. Open PowerShell **as Administrator** and run the token-bearing service installation command shown for this tunnel.
3. Keep the tunnel token private. Anyone with the token can connect another instance to the tunnel. Store it separately from the bot configuration and Vercel variables.
4. Wait for the connector to come online, then select **Continue**.

### 7. Route the two hostnames

Select the tunnel and open **Routes → Add route → Published application**. Save one route per row. Leave **Path** blank on both so the complete request path reaches the local service.

| Public hostname | Service type | Local address |
| --- | --- | --- |
| `api.example.com` | HTTP | `127.0.0.1:4567` |
| `cdn.example.com` | HTTP | `127.0.0.1:8082` |

Use **HTTP** for these local connections. Keep **HTTPS** and **WSS** in the public configuration. [WebSockets](https://developers.cloudflare.com/network/websockets/) share the API hostname, so the browser needs no separate tunnel or port.

Check that Cloudflare DNS shows both hostnames pointing to the tunnel. If migrating from direct hosting, resolve any conflicting A, AAAA or CNAME records for those names before saving the routes. Leave `bot.example.com` on Vercel. After verification, remove any old inbound forwarding rules dedicated to CoolBot.

## Verify the installation

From another network, check both public routes.

```powershell
Invoke-RestMethod https://api.example.com/api/health
Invoke-RestMethod https://cdn.example.com/coolbot/assets/coolbot-tunnel-check.txt
```

1. Expect a healthy API response and an asset response of `ok`. Delete `C:\CoolBot\data\Assets\coolbot-tunnel-check.txt` on the host once verified. Try a slash command in the test server.
2. Follow the [dashboard setup on Vercel](https://github.com/coolbot-dev/CoolBot-Dashboard-Public#deploy-on-vercel). Copy `APIBearerToken` to `API_BEARER_TOKEN` and `JWTSecret` to `JWT_SECRET`. Use `https://api.example.com/api/v1`, `/api/v2` and `/api/v3` on that same host, and `wss://api.example.com/ws/dashboard` for live updates. The dashboard uses `dashMongoURI` and the database named `dashboard-<databaseName>`.
3. Sign in and open your test server. Change a roster in one browser window and confirm a second window updates without a refresh.

## Keep it running

The tunnel runs as a Windows service. Check it with `Get-Service -Name cloudflared` and confirm its startup type is Automatic in Services. For Java and Caddy, create two Windows Task Scheduler tasks triggered **At startup**. Use the same Windows accounts you tested with, choose **Run whether user is logged on or not**, and set **Start in** to `C:\CoolBot`. Use full executable paths from `Get-Command java.exe, caddy.exe`.

| Program | Arguments |
| --- | --- |
| `java.exe` | `-jar C:\CoolBot\CoolBot.jar --nogui` |
| `caddy.exe` | `run --config C:\CoolBot\Caddyfile` |

Disable the task time limit, enable restart on failure and prevent duplicate instances. Stop the interactive processes before testing the tasks. After a reboot, check the tunnel status, the public API and a known asset.

Before upgrading, back up the configuration, data folder and databases. Keep the previous JAR. Stop the bot task, replace the JAR, restart the task and repeat the checks.

## Troubleshooting

| Symptom | First check |
| --- | --- |
| A scheduled task creates a fresh config | Check the task's Windows account and its `Documents\CoolBot2` folder. |
| Bot stays offline | Verify `connect`, the bot token and the three privileged intents. |
| Local connection refused | Check Discord readiness, `isPublicOnInternet` and port 4567 conflicts. |
| Degraded health or HTTP 503 | Check Atlas access, credentials and connectivity from Windows. |
| [Cloudflare error 1033](https://developers.cloudflare.com/support/troubleshooting/http-status-codes/cloudflare-1xxx-errors/error-1033/) | Check the Windows service and tunnel status. On restricted networks, check outbound connectivity to Cloudflare on port 7844. |
| Public route returns 502 | Test the matching local URL from Windows. Check the service is running, the port is correct and the tunnel uses HTTP. |
| Cloudflare login page appears instead of API JSON | Check whether an Access policy intercepts requests from Vercel or the browser. The standard integration expects CoolBot to handle authentication. |
| Dashboard returns 401 or live updates fail | Compare the two shared secrets and check the exact HTTPS origin in `websocketAllowedOrigins`. |
| Images return 404 | Check that Caddy's root matches `directory\Assets` and the URL includes `/coolbot/assets`. |

## Message storage and AI

CoolBot stores guild messages in MongoDB. Records can include message text and edit history, Discord IDs, display names, timestamps, attachment metadata and URLs, reaction information and a deletion flag. Deleting a message on Discord does not guarantee that the database or its backups have been erased. Treat stored history as persistent unless the operator has configured and verified a deletion process. Analytics retention settings apply to analytics data separately.

With AI chat or indexing enabled, prompts, selected conversation history, indexed channel content and retrieved context can be sent to OpenRouter and the chosen model provider. Review their retention settings before enabling these features. To opt a channel out of indexing, remove it from the indexing configuration. To stop AI chat, disable the AI feature in server settings. Neither setting stops ordinary message logging. Deny the bot access to private channels that should be excluded. Ask the operator to remove previously stored records, embeddings and backups under the server's retention policy.

## Release configuration

The optional encryption utility reads `COOLBOT_ENCRYPTION_KEY`, a Base64-encoded 32-byte random key. Keep a protected backup separate from the API bearer. Before converting any legacy values, back up the source data and original bearer. Use `AESUtil.migrateLegacy` offline and verify the converted values before replacing records or rotating the bearer.

## Development

Run `.\gradlew.bat build` for the full build. `.\gradlew.bat run --args="--nogui"` uses the current account's configuration. Use a separate account and test bot to avoid connecting a second instance to production.

- [Bot.java](src/main/java/dev/coolbot/bot/Bot.java) loads configuration and connects to MongoDB and Discord.
- [APIManager.java](src/main/java/dev/coolbot/bot/api/APIManager.java) registers REST versions 1–3, health checks and the [realtime handlers](src/main/java/dev/coolbot/bot/api/realtime).

Licensed under [Apache 2.0](LICENSE).
