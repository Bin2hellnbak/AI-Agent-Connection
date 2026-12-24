# AI Agent Connection

Ask an AI agent to build in your Minecraft world while you play. Point at a mountain, ask for a giant red dragon, then tell it to turn blue and look your way. Press **F8** to see task progress and enable live camera previews.

**[Download the mod (.jar)](https://github.com/Bin2hellnbak/AI-Agent-Connection/releases/download/v0.5.3/ai-agent-connection-0.5.3.jar)** · [All releases](https://github.com/Bin2hellnbak/AI-Agent-Connection/releases) · [Report an issue](https://github.com/Bin2hellnbak/AI-Agent-Connection/issues)

**Minecraft Java 26.4.1** · Fabric Loader 0.20.1+ · [Fabric API](https://modrinth.com/mod/fabric-api) · Java 25+

You also need [Node.js 22+](https://nodejs.org/) and an AI client that can run a local MCP server over stdio, such as Codex or Claude Code. A browser chat alone can't launch the bridge. Voice control depends on your client.

## Quick start

1. Put the **JAR** in your modpack's `mods` folder alongside Fabric API. Keep only one copy of the mod.
2. If your agent can manage local files and settings, paste this into its chat. Otherwise, use the [manual setup](#manual-setup).

> Set up AI Agent Connection on this computer. Find the Minecraft instance with the mod JAR in its mods folder. Ask me which one if there are multiple matches. Check the requirements, extract the companion folder outside mods and follow Setup.txt. Configure minecraft-builder for that instance using a stable Node.js installation. Preserve my other MCP settings. Once I've joined a private world, test where and camera without changing any blocks.

3. Back up your world. Open a **private singleplayer** world, keep it unpaused and ask your agent **“What am I looking at?”** Try your first build in a spare Creative world.

## Manual setup

1. Open a **copy** of the mod JAR as a ZIP and extract `companion` somewhere permanent outside `mods`. Leave the original JAR in place. The [same files](companion/) are also in this repository.
2. In your AI client's local MCP settings, add a stdio server named `minecraft-builder`. Use `node` or the full path to a standalone Node executable. Avoid version-specific paths inside your AI app.
3. Pass two separate arguments in order. First the absolute path to `bridge.mjs`, then the absolute path to the **instance folder** containing `mods` and `config`. In CurseForge, use **Open Folder** on your modpack to find it.
4. Reload your AI client and test the connection as described above.

<details>
<summary>Example for Codex on Windows</summary>

Replace both example paths. Add this section to `~/.codex/config.toml`, or edit the existing section if it's already there.

```toml
[mcp_servers.minecraft-builder]
command = 'node'
args = ['C:\MinecraftTools\companion\bridge.mjs', 'C:\Minecraft\Instances\MyModpack']
```

If your client cannot find Node, set `command` to the absolute path to your standalone `node.exe`.
</details>

## What the agent can do

| Tool | Purpose |
| --- | --- |
| `where` | Check your position, target block, dimension and build progress. |
| `camera` | Capture the player's screen or look at a build from another angle. |
| `scan` | Read up to 4,096 blocks at once. |
| `task` | Show the current stage from surveying through final checks. |
| `build` | Place up to 32,768 blocks per batch, with five more batches in the queue. |
| `cancel` | Stop the active job and clear the queue. |
| `undo` | Try to revert the most recent batch. Up to ten batches are held in memory. |

**Protect your world.** Only connect agents you trust. They can capture in-game views and edit blocks without survival costs. Never share `.agent-connection.json`. Opening to LAN disables the connection. Undo skips changed blocks and block entities, and cannot reverse effects such as flowing water.

## Build from source

On Windows, use PowerShell 7 and JDK 25. Launch a Minecraft 26.4.1 instance with Fabric Loader 0.20.1 and Fabric API once to populate the local libraries. Run this from the repository root with your own paths.

```powershell
./build.ps1 -Instance 'C:\Minecraft\Instances\MyModpack' -Jdk 'C:\Java\jdk-25'
```

The script uses the CurseForge folder layout by default. Supply `-Install` to point to another directory containing `versions` and `libraries` with the same profiles. The JAR appears in `build/` and includes the bridge and [setup instructions](companion/Setup.txt). The bridge uses only built-in Node modules.
