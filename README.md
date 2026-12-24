# AI Agent Connection

Ask an AI agent to build in your Minecraft world while you play. Point at a mountain, ask for a giant red dragon, then tell it to turn blue and look your way. Press **F8** to see task progress and enable live camera previews.

**[Download the mod (.jar)](https://github.com/Bin2hellnbak/AI-Agent-Connection/releases/download/v0.5.4/ai-agent-connection-0.5.4.jar)** · [All releases](https://github.com/Bin2hellnbak/AI-Agent-Connection/releases) · [Report an issue](https://github.com/Bin2hellnbak/AI-Agent-Connection/issues)

Builds use vanilla Minecraft blocks. For smoke, ask for a campfire or a signal campfire on hay. The mod adds no custom particles or world effects.

## Quick start

**Using Codex or Claude Code on the same PC as Minecraft?** Paste this into your agent. It can install the mod for you or connect an existing installation.

```text
Set up AI Agent Connection for me using this guide:
https://github.com/Bin2hellnbak/AI-Agent-Connection/blob/main/SETUP.md
Run the installer yourself. Only ask which modpack if needed.
Configure this client and test where and camera without editing my world.
```

If you have several packs, add the pack name. Once setup is ready, join a **private singleplayer** world, keep it unpaused and ask **“What am I looking at?”** Back up your world before your first build.

**What you need** · Minecraft Java 26.4.1, Fabric Loader 0.20.1+, Java 25+ and a local agent allowed to manage files and run commands. The installer can add the mod and [Fabric API](https://modrinth.com/mod/fabric-api) to compatible CurseForge packs. Windows x64 and ARM64 can get a private copy of Node automatically. Other systems need [Node.js 22+](https://nodejs.org/).

**Which AI works?** [Codex](https://developers.openai.com/codex/mcp) and [Claude Code](https://code.claude.com/docs/en/mcp) support local MCP. A local agent can also configure [Claude Desktop](https://support.claude.com/en/articles/10949351-getting-started-with-local-mcp-servers-on-claude-desktop). Ordinary [ChatGPT](https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt) and [Claude](https://support.claude.com/en/articles/11175166-get-started-with-custom-connectors-using-remote-mcp) browser chats can't launch this bridge directly. Your app may ask for permission or a restart. Voice support depends on the client.

### Updating or fixing a connection

Paste this into the same local agent, including after a CurseForge update.

```text
Update or repair AI Agent Connection using this guide:
https://github.com/Bin2hellnbak/AI-Agent-Connection/blob/main/SETUP.md
Use the latest compatible release. Keep my modpack and other settings
intact and verify the connection without editing blocks.
```

<details>
<summary><strong>Prefer manual setup?</strong></summary>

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

Run `node --test tests/setup.test.mjs` to check setup and the bridge with temporary fixtures. These tests never open Minecraft.

On Windows, use PowerShell 7 and JDK 25. Launch a Minecraft 26.4.1 instance with Fabric Loader 0.20.1 and Fabric API once to populate the local libraries. Run this from the repository root with your own paths.

```powershell
./build.ps1 -Instance 'C:\Minecraft\Instances\MyModpack' -Jdk 'C:\Java\jdk-25'
```

The script uses the CurseForge folder layout by default. Supply `-Install` to point to another directory containing `versions` and `libraries` with the same profiles. The JAR appears in `build/` and includes the bridge and [setup instructions](companion/Setup.txt). The bridge uses only built-in Node modules.
