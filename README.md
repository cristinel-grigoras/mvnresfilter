# Maven Resource Overlay

IntelliJ IDEA plugin that completes IDEA's own support for `maven-war-plugin` when building exploded WAR artifacts.

IDEA already filters `<resources>`, `<webResources>` and `web.xml` for artifacts imported from Maven. This plugin runs after IDEA's build and corrects only the files that still have unresolved `${...}` placeholders.

## What it adds

| Case | IDEA alone | With the plugin |
|---|---|---|
| `jboss-web.xml` and other server descriptors with `<filteringDeploymentDescriptors>` | not filtered | filtered |
| Filtered `<webResources>` entry on `src/main/webapp`, together with `<filteringDeploymentDescriptors>` | not filtered | filtered |
| Several `<webResources>` entries for the same folder | only one is used | all are used |
| Exploded WAR artifact you created yourself | not filtered | filtered |
| Server descriptors in a WAR unpacked inside an exploded EAR | not filtered | filtered |

Everything else is left exactly as IDEA built it.

## Filtering more files

Descriptor filtering covers a fixed list (see `DESCRIPTORS` in `WarPlan.kt`). Other XML files are not touched, because `${...}` in them may be meant for the application at runtime, for example in Spring.

To filter any other file, use the standard Maven configuration. It also works with `mvn package`:

```xml
<webResources>
    <resource>
        <directory>src/main/webapp</directory>
        <filtering>true</filtering>
        <includes>
            <include>js/config.js</include>
        </includes>
    </resource>
</webResources>
```

Note: command-line Maven itself filters only `web.xml` through `<filteringDeploymentDescriptors>`. If `mvn package` must filter `jboss-web.xml` too, list it in `<includes>` as above.

## Usage

1. Tick the profile in the Maven tool window and reload the Maven project
2. Build the exploded artifact (Build → Build Artifacts)

The build output shows how many files the plugin updated.

## Limitations

- Packed archives (`.war`, `.ear`, `.jar`) are not changed
- Only the default delimiters `${...}` and `@...@` are supported
- Builds delegated to Maven are not touched; Maven does the work there

## Requirements

IntelliJ IDEA Ultimate 2025.2+

## Building from source

```bash
./gradlew build          # compile, unit tests, real IDEA build tests
./gradlew runIde         # sandbox IDE with the plugin
./gradlew buildPlugin    # plugin ZIP
```

## License

Copyright (c) Cristinel Grigoras. All rights reserved.
