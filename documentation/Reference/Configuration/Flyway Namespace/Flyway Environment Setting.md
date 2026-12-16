---
subtitle: flyway.environment
---

## Description

The name of the environment you wish Flyway to load configuration from. It points at the specific environment config with the same name.

This can be used to switch between multiple environments set in the TOML config file.

For more on the parameters that can be set inside the environment, see [here](<Configuration/Environments Namespace>).

## Type

String

## Default

`"default"`

## Usage

### Flyway Desktop

This can't be set in a config file via Flyway Desktop. This is set explicitly under the hood in Flyway Desktop invocations to flyway command line.

### Command-line

```powershell
./flyway -environment=env1 info
```

### TOML Configuration File

```toml
[environments.env1]
url = "jdbc:h2:mem:flyway_db"
user = "myuser"
password = "mysecretpassword"

[flyway]
environment = "env1"
```

### Environment Variable

```properties
flyway_environment=env1
```

_Note: The environment variable has to be lower case_

### API

```java
Flyway.configure()
    .environment("env1")   
    .load()
```

## Notes

Flyway always creates an environment named `default`. If you don't set `environment`, Flyway uses this environment.

`environment` can't be set together with [`environmentGroup`](<Configuration/Flyway Namespace/Flyway Environment Group Setting>). To run a command against several environments, use `environmentGroup` instead. Using an environment setting without naming an environment, such as `-url` or `-connectRetries`, is the same as configuring `default` and using it, so it can't be used with `environmentGroup` either.

Do not define an environment named `default`, as this is intended for internal use where you are not configuring your own environments. Instead, give each environment a descriptive name, such as `development` or `production`, and select it with `environment`.
