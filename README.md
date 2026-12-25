# WebRobot CLI

[WebRobot](https://www.webrobot.eu) from your terminal: projects, pipelines and jobs, datasets, AI agents, vertical apps,
fine-tuning and model serving, credits. It needs Java 11 or later.

## Install

Download `webrobot-cli-uber.jar` from the [latest release](https://github.com/WebRobot-Ltd/WebRobot-CLI/releases/latest):

```bash
curl -fLo webrobot-cli.jar https://github.com/WebRobot-Ltd/WebRobot-CLI/releases/latest/download/webrobot-cli-uber.jar
alias webrobot="java -jar $PWD/webrobot-cli.jar"
```

## Sign in

Create an API key in the [console](https://www.webrobot.eu), under **API keys**. It is written as `key_id:secret`.

```bash
export WEBROBOT_API_KEY="key_id:secret"
webrobot auth me
```

To keep it, run `webrobot config init`, or write `~/.webrobot/config.cfg` from [config.example.cfg](config.example.cfg).

## First commands

```bash
webrobot project list
webrobot manifest apply -f books.yaml            # project, pipeline and job in one file
webrobot job execute -p <projectId> -j <jobId>
webrobot agentic run -p <profileId> --input topic="market prices"
webrobot credits balance
webrobot api GET /datasets                       # any operation of the API
```

`webrobot --help` lists the groups and `webrobot <group> --help` their commands. The full list, in Italian, is in
[docs/CLI-COMMANDS.md](docs/CLI-COMMANDS.md).

Commands that switch on a machine you pay for by the hour (`models serve`, `fine-tuning start`, `chat create`) only
start with `--yes`.

## Coming from 0.3

- The API address is now `https://api.webrobot.eu/api`. Configuration files with the old address keep working.
- `--output` chooses the format (`table`, `json`, `yaml`) everywhere. The commands that write a file use
  `-o` or `--output-file`.
- New groups: `agentic`, `apps`, `chat`, `models`, `fine-tuning`, `credits`, `api`.

## Build

```bash
mvn package -DskipTests -Drevision=0.4.0
java -jar target/webrobot-cli-0.4.0-uber.jar --help
```

A release is made by pushing a tag, for example `v0.4.0`.

## Help

[Documentation](https://docs.webrobot.eu) · [Report a problem](https://github.com/WebRobot-Ltd/WebRobot-CLI/issues)
