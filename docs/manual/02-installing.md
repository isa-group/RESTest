# Installing RESTest

Choose one way to put `restest` on your `PATH`. The examples use release 2.5.0.

| If you have | Choose | Java |
|---|---|---|
| Homebrew on macOS or Linux | [Homebrew](#with-homebrew) | Homebrew installs Java 21 |
| jbang on macOS, Linux or Windows | [jbang](#with-jbang) | jbang can download a JDK |
| Docker | [Container image](#with-docker) | The image includes Java |
| Java 21 or later | [Release archive](#with-java) | A runtime suffices |
| Git and a JDK 21 or later | [Source](#from-the-source) | The JDK includes the compiler |

## With Homebrew

Install the latest release with [Homebrew](https://brew.sh/). Homebrew fetches the `isa-group/tap` installation instructions automatically.

```bash
brew install isa-group/tap/restest
```

```bash
restest version
```

```
RESTest 2.5.0
Java 21.0.13.0.3 (Homebrew), Mac OS X 26.7.2 aarch64
```

- The command uses the Java 21 from Homebrew even if `JAVA_HOME` points elsewhere.
- For a specific RESTest version, choose the image or archive. For a specific Java version, choose the archive.
- [Installation measurements](../adr/0040-homebrew.md) include dependencies.
  The first installation took 625 MB on macOS and 823 MB on Ubuntu 24.04.
  In the Homebrew Linux image, an older C library brought the total to 1,506 MB.

## With jbang

Install [jbang](https://www.jbang.dev/download/) and use the full catalog address.
**Do not shorten the address to `restest@isa-group`.** The short form can run a different program.

1. jbang first checks the current folder and its parents for `jbang-catalog.json` or an `isa-group/` folder.
2. If no local catalog matches, jbang tries GitHub. If that fails, it can try `isa-group` on GitLab and then Bitbucket.

The [GitHub Pages address](../adr/0045-jbang.md) bypasses these lookups.

```bash
jbang app install restest@https://isa-group.github.io/jbang-catalog/jbang-catalog.json
```

If `~/.jbang/bin` is missing from `PATH`, the first `jbang app install` adds it.
Open a new terminal after installation.

| System | Where jbang changes the search path |
|---|---|
| macOS | `~/.zshrc` and `~/.bash_profile` |
| Linux | `~/.bashrc` and `~/.zshrc` |
| fish on macOS and Linux | `~/.config/fish/conf.d/jbang.fish` |
| Windows | Your user account settings for `Path` |

- Without Java, jbang also sets `JAVA_HOME` to the JDK 17 it downloads for itself by default.
  The [release archive](#with-java) requires Java 21 or later.
- To undo the changes, remove the lines jbang added and its `jbang.fish` file.
  On Windows, remove the added `Path` entry and restore the previous `JAVA_HOME` setting.

Check the installation.

```bash
restest version
```

```
RESTest 2.5.0
Java 27.0.1.0.2 (Eclipse Adoptium), Mac OS X 27.0.1 aarch64
```

On Windows, run `restest.cmd version` if PowerShell blocks `restest.ps1`.

```
RESTest 2.5.0
Java 27.0.1.0.2 (Eclipse Adoptium), Windows Server 2025 10.0 amd64
```

To run without installing the command, use the same alias directly.

```bash
jbang restest@https://isa-group.github.io/jbang-catalog/jbang-catalog.json version
```

- jbang runs the latest release in its catalog. It caches the catalog for 12 hours.
  Use `jbang --fresh restest@https://isa-group.github.io/jbang-catalog/jbang-catalog.json version` to refresh it now.
- With a JDK 21 or later, expect 37 MB of libraries in `~/.m2/repository`.
  Without Java, allow about 600 MB more for Java in `~/.jbang`.
- To share one JDK, set `JBANG_DEFAULT_JAVA_VERSION=21` before the first jbang command.
  The measured download for Java 21 was 335 MB. The choice affects other jbang programs too.

If `[jbang]` reports a failure before RESTest starts, jbang writes no run report.
Check the message before interpreting the exit code.

| Code | What failed |
|---|---|
| `1` | jbang could not fetch a library |
| `2` | jbang could neither find nor install Java, or found no catalog with that name |
| `3` | jbang knew the catalog but could not download it |
| `4` | jbang encountered an internal error |

The initial download can also return a [`curl` code](../command-line.md#numbers-restest-does-not-choose).
Use `jbang app uninstall restest` to remove the command.

## With Docker

Check Docker and run the image once to download it.

```bash
docker --version
```

```
Docker version 29.8.2, build 7fc2dff
```

```bash
docker run --rm ghcr.io/isa-group/restest:2.5.0 version
```

```
RESTest 2.5.0
Java 21.0.13 (Eclipse Adoptium), Linux 7.0.14-linuxkit aarch64
```

[Measured compressed sizes](../adr/0032-how-a-release-is-published.md) were 145 MB for `amd64` and 143 MB for `arm64`.

### Reading files and keeping reports

Run this command from the folder containing `openapi.yaml`. Substitute the address of your test API.

```bash
docker run --rm -v "$PWD:/work" ghcr.io/isa-group/restest:2.5.0 run openapi.yaml --url https://api.example.com --budget 30s
```

- `-v "$PWD:/work"` makes the current folder available inside the container.
  Use paths relative to that folder for the document and other inputs.
- Look for `restest-out/` in the same folder.
  Without the mount, `--rm` removes the report with the container.

### Running the examples with one command

Save this wrapper as `~/.local/bin/restest`. Check for an existing command there before writing the file.

```bash
mkdir -p ~/.local/bin
printf '%s\n' '#!/bin/sh' 'exec docker run --rm -v "$PWD:/work" --user "$(id -u):$(id -g)" -e RESTEST_AUTH --add-host=host.docker.internal:host-gateway ghcr.io/isa-group/restest:2.5.0 "$@"' > ~/.local/bin/restest
chmod +x ~/.local/bin/restest
export PATH="$HOME/.local/bin:$PATH"
```

| Option in the script | Why it matters |
|---|---|
| `--user` | On Linux the report files belong to your user |
| `-e RESTEST_AUTH` | Passes a [credential](08-an-api-that-asks-for-a-key.md) from the environment |
| `--add-host` | Gives the container a name for the host machine |

Add a separate `-e` for each [setting](07-settings.md) you pass through the environment, such as `-e RESTEST_ENGINE_MAX_CONCURRENCY`.

### Reaching an API on your machine

Inside the container, `localhost` means the container itself.
Use `host.docker.internal` for the host machine in the examples that follow.

```bash
restest run http://host.docker.internal:9966/petclinic/v3/api-docs --budget 30s
```

- The clinic builds the server URL in its document from the host you use to fetch it.
- If the document names `http://localhost:8080`, also pass `--url http://host.docker.internal:8080`.
- On Linux, an API listening only on `127.0.0.1` cannot accept connections on the gateway address.
  Replace the `--add-host` option with `--network host` and use `localhost` again.
- On macOS and Windows, Docker Desktop can reach a loopback service through `host.docker.internal`.

## With Java

Check for Java 21 or later. If necessary, install a runtime such as [Eclipse Temurin](https://adoptium.net/) and reopen the terminal.

```bash
java -version
```

```
openjdk version "25.0.4.1" 2026-08-18 LTS
OpenJDK Runtime Environment Temurin-25.0.4.1+1 (build 25.0.4.1+1-LTS)
OpenJDK 64-Bit Server VM Temurin-25.0.4.1+1 (build 25.0.4.1+1-LTS, mixed mode, sharing)
```

Download the `.tgz` or `.zip` archive from the [release page](https://github.com/isa-group/RESTest/releases/tag/v2.5.0).
[ADR-0032](../adr/0032-how-a-release-is-published.md) measured 34 MB for each format.

```bash
curl -fLO https://github.com/isa-group/RESTest/releases/download/v2.5.0/restest-2.5.0.tgz
tar -xzf restest-2.5.0.tgz
restest-2.5.0/bin/restest version
```

```
RESTest 2.5.0
Java 25.0.4.1 (Eclipse Adoptium), Mac OS X 27.0.1 aarch64
```

Check the archive against the published checksums in the same directory.

```bash
curl -fLO https://github.com/isa-group/RESTest/releases/download/v2.5.0/checksums_sha256.txt
sha256sum --ignore-missing -c checksums_sha256.txt
```

Look for `restest-2.5.0.tgz: OK`. On macOS, substitute `shasum -a 256` for `sha256sum`.

| Folder | Contents |
|---|---|
| `bin/` | Launchers |
| `lib/` | RESTest and its libraries |
| `schemas/` | [JSON Schemas](../schemas.md) for dictionaries and plans |
| `skills/` | [Instructions for coding agents](../for-coding-agents.md) |

Keep the folders together. Add the launcher directory to your path.

```bash
export PATH="$PWD/restest-2.5.0/bin:$PATH"
```

On Windows, unpack the ZIP file. Run `restest-2.5.0\bin\restest.cmd` at the command prompt or `restest-2.5.0/bin/restest` in Git Bash.

The launcher checks `JAVA_HOME` first, then uses `PATH` if `JAVA_HOME` is unset.
If it cannot use Java, it exits with `127`.

```
restest: RESTest needs Java 21 or later, and /opt/java/openjdk/bin/java is Java 17.0.20.1.
Set JAVA_HOME to a Java 21 or later.
```

## From the source

Check that `javac -version` reports 21 or later and that Git runs.

```bash
git --version
```

```
git version 2.54.0 (Apple Git-157)
```

Build the release with the Maven wrapper in the checkout.

```bash
git clone --branch v2.5.0 https://github.com/isa-group/RESTest.git
cd RESTest
./mvnw -q package -DskipTests
```

- Omit `--branch v2.5.0` to build the default branch.
- The wrapper downloads build dependencies on first use. `-q` reduces output and `-DskipTests` skips the tests.
- Run `./restest` from the checkout or add the checkout to your path.

```bash
export PATH="$PWD:$PATH"
```

On Windows, use [Git Bash](https://git-scm.com/download/win) for `./restest`.
You can also build with `mvnw.cmd` at the command prompt.

## Checking that it works

```bash
restest version
```

- Include both lines in bug reports. They identify RESTest, Java and the platform.
- Use `restest help` for commands and `restest help run` for options and exit codes.
- To keep a path change, add the `export` line to `~/.bashrc` or `~/.zshrc`.
  Replace `$PWD` with the full path to the folder.

## Updating

- Homebrew users can run `brew upgrade restest`.
- [jbang](#with-jbang) refreshes the catalog automatically.
- For Docker, change the version in the wrapper.
- For an archive, unpack the new release and point `PATH` at its `bin/`.
- For a checkout, substitute the desired tag below. The clean build removes jars from the previous version.

  ```bash
  git fetch --tags
  git checkout v2.5.0
  ./mvnw -q clean package -DskipTests
  ```

[Next — A first run](03-a-first-run.md)
