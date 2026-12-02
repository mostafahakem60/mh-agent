# MH Agent phone bridge (stdio)

**This needs the free MH Agent app on your Android phone: [download the APK](https://t.me/editortrue/releases/latest/download/mh-agent.apk) or see [MH Agent on GitHub](https://t.me/editortrue).** MH Agent lets AI agents read your screen, tap and type, and asks before anything risky. No root, no adb.

MH Agent's phone tools (read the screen, tap, type, scroll, open apps, screenshots, notifications, the background browser…) are an MCP server inside the MH Agent app on your Android phone. This bridge speaks MCP over stdio and passes every request on to MH Agent, for any MCP client that starts servers as a command. It has no dependencies (Node 18+).

## From a computer (over Tailscale)

With the phone and the computer on the same tailnet, switch on **Settings → Phone tools in your own sessions → Phone tools on Tailscale** in MH Agent. It shows the phone's address. Then:

```bash
claude mcp add -s user phone -e BUDDY_URL=http://<phone's Tailscale address>:8765 -- npx -y buddy-phone-bridge
```

On Windows (not WSL), Claude Code starts npx through cmd: `... -- cmd /c npx -y buddy-phone-bridge`.

Or in any MCP client's config:

```json
{
  "mcpServers": {
    "phone": {
      "command": "npx",
      "args": ["-y", "buddy-phone-bridge"],
      "env": { "BUDDY_URL": "http://<phone's Tailscale address>:8765" }
    }
  }
}
```

The first time the agent uses a phone tool, the phone asks you to pair this computer, on a card that names it and its Tailscale address. Approve it and the bridge keeps the key it gets in your settings folder (`~/.config/buddy-phone-bridge/keys.json`, or `%APPDATA%\buddy-phone-bridge\keys.json` on Windows), so later starts need no card. Remove the computer in MH Agent's Settings and its key stops working: the next call asks to pair again.

## On the phone itself (Termux)

```bash
BUDDY_TOKEN=<token from MH Agent's Settings> npx -y buddy-phone-bridge
```

Most agents on the phone connect to `http://127.0.0.1:8765/mcp` directly instead: MH Agent's Settings give the command for Claude Code, Codex, OpenCode, Antigravity, Grok, Copilot and Pi.

## Settings

- `BUDDY_URL`: MH Agent's address, `http://127.0.0.1:8765` if not set (with or without `/mcp`).
- `BUDDY_TOKEN`: a token to use instead of pairing (with or without `Bearer `).

When MH Agent can't be reached, the bridge still lists the tools (from `tools.json`, a copy of MH Agent's list) and each call says why it couldn't run; that's also what happens in the Dockerfile's container, which has no phone.

MH Agent is an independent project, not made by or affiliated with Anthropic, OpenAI, Google or xAI.
