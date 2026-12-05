# bbg — Global Babashka Tasks

Personal dev-environment utilities available from any directory, powered by [Babashka](https://babashka.org/).

This is also a recipe for building your own global task system with Babashka. The harness is tiny — a shell wrapper, a [bb.edn](bb.edn) with thin task definitions, and implementation modules in [scripts/](scripts/). Copy or be inspired by the pattern if it looks interesting. Delete any tasks that don't seem relevant to your workflows.

The **bbg** skill, in the babashka plugin of [awesome-backseat-driver](https://github.com/BetterThanTomorrow/awesome-backseat-driver), teaches an agent this recipe, from setting it up from scratch to `bb-nrepl` and the worktree commands.

## How It Works

It's basically this, from @borkdude: https://clojureverse.org/t/help-utilizing-babashka-tasks-globally/8026/2

The `bbg` wrapper uses `bb --config ~/.config/bbg/bb.edn` so that Babashka finds the task definitions and scripts regardless of where you invoke it, while keeping your working directory intact. A symlink at `~/bin/bbg` points to the wrapper script. (Relying on `~/bin` being in your `$PATH`.)

```sh
bbg tasks          # list available tasks
bbg <task> [args]
```

### Zsh Completions

Source [completions.zsh](completions.zsh) in your `.zshrc` to get tab completion for tasks and their CLI options:

```sh
source ~/.config/bbg/completions.zsh
```

### Using these tasks from your own bbg

You can also keep a bbg of your own and take tasks from this one, without copying them. Clone this repo, and add the clone as a dep in your bbg's `bb.edn`. Its [deps.edn](deps.edn) brings the modules, mdq, the worktree library and what they need. Then your tasks can call them:

```clojure
{:deps {pez/my-bbg {:local/root "/Users/you/path/to/my-bbg"}}
 :tasks {mdq {:doc "Query Markdown (jq for Markdown)"
              :requires ([mdq])
              :task (mdq/exec! *command-line-args*)}}}
```

If you use the `watch` module, for test watchers, declare its pod in your `bb.edn` as well: `:pods {org.babashka/fswatcher {:version "0.0.7"}}`.

## Structure

```
bbg                  # Wrapper script (symlinked from ~/bin/bbg)
bb.edn               # Thin task wrappers → scripts/
deps.edn             # Paths and deps, so another bbg can use the modules
scripts/             # Task implementation modules
  mdq/               # mdq sub-project (Markdown query tool)
lib/worktrees/       # The worktree library, behind worktree, lock and claim
completions.zsh      # Zsh tab completions
test/                # Unit and E2E tests
dev/
  test-specs/        # TOML-based E2E test specifications
    md_cases/        # Upstream specs (cached from yshavit/mdq)
    local/           # bbg-specific specs
LICENSE              # MIT
```

## Tasks

The tasks here are personal utilities — they may or may not be useful to anyone else, but they demonstrate the pattern.

| Task | What it does | Notes |
|------|-------------|-------|
| `mdq` | Query/transform Markdown documents (jq for Markdown, faithful port of [mdq](https://github.com/yshavit/mdq)) | `bb` needs to be from commit `44d1c0d` or later (`bbg bb` shows status) |
| `bb` | Manage Babashka binaries — download, switch between versions | Relies on `gh` |
| `clj` | Switch between deps-clj and Homebrew Clojure installations | |
| `java` | Get help with switching between Java major versions via SDKMAN | |
| `cursor-sync` | Export or install pinned Cursor extensions | Uses `extensions.txt` in Cursor’s User directory |
| `loc` | Count lines of code (wraps `cloc`) | |
| `bb-nrepl` | Start a Babashka nREPL server (random port) | Writes port to `./bb/.nrepl-port`; optional `--port <n>` |
| `clojure-atlas` | Build [clojure-atlas](https://github.com/Bariscanates404/clojure-atlas) graphs, and keep one shared clojure-atlas server running for every repo you have built | Needs the `clojure-atlas` CLI |
| `worktree` | Prepare, list, stop and remove the worktrees a project's `worktrees.edn` describes | A library in [lib/worktrees](lib/worktrees); the **bbg** skill guides a project's setup |
| `lock` | Run a command in a checkout, one run at a time across a project's checkouts | Part of the worktree library |
| `claim` | Take or release a claim on a resource a project's checkouts share | Part of the worktree library |

### mdq — Markdown Query Tool

The most substantial piece here. A Babashka implementation of [yshavit/mdq](https://github.com/yshavit/mdq), written to the [mdq spec](https://github.com/yshavit/mdq/tree/main/tests/md_cases). Selectors mirror the Markdown they match — `# heading`, `- list item`, `` ```language ``, `[link](url)`, etc. — and chain via pipes.

```sh
echo "# Intro\nHello\n# Details\nWorld" | bbg mdq '# Details'
# → ## Details
# → World
```

Supports text matchers (substring, `"exact"`, `/regex/`, `^anchor$`), search-and-replace (`!s/pattern/replacement/`), and output as Markdown, JSON, or EDN. See the [mdq user manual](https://github.com/yshavit/mdq/wiki/Full-User-Manual) for the full selector reference.

#### Differences from upstream mdq

Since bbg uses `babashka.cli` for argument parsing, there are a few CLI-level differences:

- **Dash-selectors need `--`**: Queries starting with `-` are misinterpreted as flags. Use `bbg mdq -- - list item` instead of `bbg mdq '- list item'`.
- **Space-separated flags**: `-o plain`, no support for `-oplain`.
- **Flags before positionals**: Flags placed after positional arguments leak into `:args`.

### bb

Meta... It makes it easy to switch to latest or some particular version of `bb`. Or to latest from `master`, or even to a version as built form a PR. Created because to make the `mdq` use Instaparse, I needed a yet to be released version of `bb`:

```sh
bbg bb master
```

And just `bbg bb` gives you status of what you are using and what is available.

### cursor-sync

Record installed extensions on the source Mac:

```sh
bbg cursor-sync --export
bbg cursor-sync --export --apply
```

`--export --apply` writes a sorted `extensions.txt` to `~/Library/Application Support/Cursor/User`, alongside settings and keybindings in the `cursor-user` repository. Each entry pins a version, such as `betterthantomorrow.calva@2.0.598`. Commit and push that file with your settings, then pull the repo on the other Mac.

Preview and apply the manifest there:

```sh
bbg cursor-sync --import
bbg cursor-sync --import --apply
```

`--import --apply` installs missing extensions and changes differing versions to match the manifest, including downgrades. Extra local extensions stay installed. Unavailable versions are reported as failures; install those from a trusted VSIX and rerun import. The task verifies the installed versions after applying the plan.

Use `--file PATH` for another manifest and `--cursor PATH` for another Cursor executable. The task handles the default Cursor installation and User directory on macOS. It does not commit, push, pull, or transfer extension settings, authentication, or enablement state.

### bb-nrepl

Afaik, `bb` does not write an `.nrepl-port` that nREPL clients can use for knowing where to connect. `bbg bb-nrepl` exists to fix that. If you are a [Calva](https://calva.io) user, by defaul, Calva will look for Babashka's port file in `<project-root>/bb/.nrepl-port`, so that's where this task puts it. (Albeit, if you are using Calva Jack-in to start and connect the Babashka repl, you don't need this task, Calva will figure out the port anyway.)

### clojure-atlas

[clojure-atlas](https://github.com/Bariscanates404/clojure-atlas) gives AI agents a structural map of a Clojure codebase, built with clj-kondo: callers, blast radius, map keys, tests, and more. Its `clojure-atlas serve` shares the graphs between all your agent sessions over local HTTP (I often have 10–15 sessions open), and picks up a rebuilt graph without restarting them. It serves the repos you name when it starts, though, and I build graphs for different projects at different times. This task fills that gap.

```sh
bbg clojure-atlas build --repo ~/Projects/my-app
bbg clojure-atlas serve
```

`build` writes the graph to `<repo>/.clojure-atlas/graph.json.gz`, and adds the repo to a registry of repos to serve. Without `--repo` it builds the current directory. `serve` makes sure one `clojure-atlas serve` runs on `127.0.0.1:7979` (or `--port <n>`) with every registered repo, and starts it again when the registry changes. (`serve --repo` registers a repo without building it.) You can run `serve` in several places at once. The one that holds the port does the serving, and the others stand by and take over if it stops.

I run `serve` as a macOS launch agent, so the server is up from login and comes back if it dies:

```sh
bbg clojure-atlas install-agent
```

That writes `~/Library/LaunchAgents/com.<you>.clojure-atlas.plist` (or `--label <label>`), with a `PATH` that reaches `bbg`, `bb`, `clojure-atlas` and `node` where they are on yours, and loads it. Run it again after you move any of them, and it replaces the agent. The server logs to `~/Library/Logs/clojure-atlas.out.log` and `clojure-atlas.err.log`. After that, building a repo is all it takes for its graph to be served.

An MCP client reaches a repo's graph at `http://127.0.0.1:7979/mcp?repo=<absolute repo path>`, with the bearer token clojure-atlas keeps in `~/.cache/clojure-atlas/http-token`. `bbg clojure-atlas headers` prints that header as JSON, which is what Claude Code's `headersHelper` wants, so a project's `.mcp.json` can wire it without the token in the file:

```json
"clojure-atlas": {
  "type": "http",
  "url": "http://127.0.0.1:7979/mcp?repo=/Users/you/Projects/my-app",
  "headersHelper": "bbg clojure-atlas headers"
}
```

The `clojure-atlas` CLI isn't on npm. Install it from a clone you have read, with `npm ci`, `npm pack`, and `npm install -g ./clojure-atlas-<version>.tgz`. And add `**/.clojure-atlas/` to your global gitignore, so the graphs stay out of your repos.

## Development

There are some hidden tasks to aid in development of tasks and bbg:

| Task | What it does | Notes |
|------|-------------|-------|
| `-bbg:test:unit` | Run unit tests | `mdq`, `cursor-sync`, `clojure-atlas`, and the worktree library |
| `-bbg:test:e2e` | Run E2E tests against TOML spec files | Only `mdq` for now |
| `-bbg:test:worktrees` | Run the worktree, lock and claim commands in scratch projects, with real git and processes | |
| `-bbg:watch:unit` | Auto-rerun unit tests on file changes | |
| `-bbg:watch:e2e` | Auto-rerun E2E tests on file changes | |

### Testing

- **Unit tests** (`bb -bbg:test:unit`) — `clojure.test` tests for mdq, cursor-sync, clojure-atlas, and the worktree library
- **E2E tests** (`bb -bbg:test:e2e`) — Runs mdq against TOML spec files that define input markdown, CLI args, and expected output
- **Worktree tests** (`bb -bbg:test:worktrees`) — Runs the worktree, lock and claim commands in scratch projects
- **Watch tasks** — `bb -bbg:watch:unit` and `bb -bbg:watch:e2e` rerun on changes to `scripts/` and `test/`, and also `lib/` for unit tests and `dev/test-specs/` for E2E

Run the tests from the repo's folder. E2E specs live in [dev/test-specs/](dev/test-specs/). The [md_cases/](dev/test-specs/md_cases/) directory caches upstream specs from the Rust mdq project; [local/](dev/test-specs/local/) holds bbg-specific tests. Use `bb -bbg:test:e2e --refresh` to re-download upstream specs.

Run the Cursor sync tests in the connected REPL:

```clojure
(require 'cursor-sync-test :reload)
(clojure.test/run-tests 'cursor-sync-test)
```

### Agent Configuration

The mdq sub-project has an [AGENTS.md](scripts/mdq/AGENTS.md) for AI agents, with pipeline architecture, selector reference, and function contracts.

## Sponsor my open source work ♥️

This and many other projects are provided to you open source and free to use as you wish, by Peter Strömberg a.k.a. PEZ.

* https://github.com/sponsors/PEZ

## Licence

[MIT](LICENSE)

(Free to use and open source. 🍻🗽)

## Happy coding! ❤️

With or without AI 😀
