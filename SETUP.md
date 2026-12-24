# AI Agent Connection • agent setup

This is a checklist for a local agent with permission to manage the user's Minecraft instance and local MCP settings. Do the work for the player. Give short updates in plain language. Keep their saves, unrelated settings and other modpacks intact.

## 1. Find the right client and pack

- Use your own local client by default. Use `codex` for Codex, `claude-code` for Claude Code or `claude-desktop` when configuring Claude Desktop. Only configure the requested client. A browser-only chat cannot start this local stdio server. If you have no local access, explain that once and point the player to a local agent.
- Fetch a fresh copy of [main](https://github.com/Bin2hellnbak/AI-Agent-Connection/archive/refs/heads/main.zip) into a separate working folder. Inspect the setup files before running them. Check the [latest release](https://github.com/Bin2hellnbak/AI-Agent-Connection/releases/latest) matches the version in `src/fabric.mod.json` and the installer. This setup targets **0.5.4 for Minecraft Java 26.4.1**. Never downgrade a newer build.
- Run from that folder. On Windows use `.\setup.cmd`. It uses standalone Node 22+ or obtains a checksum-verified private copy from nodejs.org on x64/ARM64. No administrator access or global PATH change is needed for that copy. On macOS or Linux use `node ./setup.mjs` with a stable Node 22+ installation, installing it through the user's normal trusted package manager if needed.
- Start with `--list`. It checks common launcher folders. For a custom location, look at the launcher's instance paths and pass `--root "<folder containing packs>"` or `--instance "<pack folder>"`. Never print tokens or launcher account files. The instance contains `mods`, not a save or the mods folder itself.
- Prefer the one pack containing the mod. Otherwise use the sole compatible CurseForge profile. For several matches ask **“Which modpack should I use?”** and show the names. If the player named a pack, respect it. Never silently pick a different pack to work around an error.
- Verify Minecraft **26.4.1**, Fabric Loader **0.20.1+**, Java **25+** (check the launcher runtime) and compatible Fabric API. For an incompatible pack, offer to create a separate compatible profile using the launcher with permission. Do not switch an existing world's Minecraft version. For other launchers without CurseForge metadata, confirm the versions yourself and install missing files from the official URLs in `setup.mjs` after checking SHA-256. The installer can then connect to the selected pack.

## 2. Install and connect

Example for Codex on Windows. Replace `codex` with the selected client. Append `--instance "<full path>"` to each command for an explicit selection.

```powershell
.\setup.cmd --list
.\setup.cmd --client codex --check
.\setup.cmd --client codex
```

The tool installs a missing release JAR and Fabric API for a recognized compatible CurseForge pack, verifies new files by SHA-256, places the portable bridge in `~/.ai-agent-connection`, and configures the user-level `minecraft-builder` server. It backs up existing settings before a change. It never needs an API key, public port, remote tunnel or world file.

- If setup reports an existing disabled server, a conflicting mod, or a protected setting, diagnose it before proceeding. Respect user choices and required permission prompts. For custom settings use the client's supported tools or a format-aware editor. Preserve unrelated values, permissions and other servers. Keep backups private. Never share `.agent-connection.json`.
- Check the client sees the right server, executable and two separate absolute arguments (permanent bridge, then instance). Check for project overrides or nonstandard profiles. Reload MCP if the client supports it. If a restart is necessary, tell the player which app needs restarting. Never force-quit a game or interrupt jobs.
- If Minecraft was already running when mods were added, it needs a relaunch. If only MCP settings changed, leave Minecraft running.

## 3. Test without editing

When the player is in a private, unpaused singleplayer world with Minecraft rendering, call **where** then **camera** through the client. Verify the position and image. Do not place blocks or save screenshots. If the current chat has not reloaded the tools, test the installed bridge directly with the same arguments plus `--verify`.

```powershell
.\setup.cmd --client codex --verify
```

Report what actually passed. A successful tool listing alone means **configured, waiting for a world**. A direct bridge test verifies the game connection, not whether the current chat has reloaded. If necessary leave one clear next step, for example “Join Dragon Peak in singleplayer and ask ‘What am I looking at?’” Otherwise say the pack name and that it is ready. F8 controls previews and task progress.

## Updates and repairs

When the selected instance has a verified 0.5.3 JAR and the player wants setup or an upgrade, ensure that instance is closed and add --update to the setup command. The installer checks the new download and backs up the old JAR outside mods. Leave unknown JARs alone. The 0.5.4 update removes the old fixed smoke effect. Never change an existing world to compensate without a separate request.

On a repair or update request, get the latest setup instructions again. Compare the installed mod, launcher requirements and release assets. If CurseForge already updated the JAR, keep it and refresh the bridge and client settings for that release. For a manual upgrade, verify the replacement against the release checksum before moving the previous mod to a private backup outside `mods` with Minecraft closed. Keep one active copy. Never overwrite a custom build, downgrade, or change unrelated dependencies silently. Recheck the client and repeat the read-only test. No automatic downloads run in the background.
