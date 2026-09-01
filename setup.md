# Setup

1. Clone the [Graal repository](https://github.com/oracle/graal) _next to_ this repository.
2. Put **MX** from the graal repo on the path
3. Install [GraalVM](https://www.graalvm.org/) version 25.3.4
4. Run `l_.sh` scripts

### Optionals for IntelliJ

- Run `mx intellijinit` to initialize the project
- Enable autoformat and optimize imports on save
- Use the JetBrains File Watchers plugin
    - Set up scope
        - Name: `language_src_scope`
        - Pattern:
          `src[lualanguage]:at.jku.ssw.lua..*&&!src[lualanguage]:at.jku.ssw.lua..*Gen&&!src[lualanguage]:at.jku.ssw.lua.LuaLanguageProvider`
    - Set up watcher
        - Scope: `language_src_scope`
        - Program: `/path/to/mx`
        - Arguments: `build --dependencies LAUNCHER`
        - Working directory: `/path/to/trufflelua`
        - Environment variables: `JAVA_HOME=/path/to/graalvm`
        - Show console: `Never`
- Main method should be runnable with the following arguments:
    - VM args:
        - `--enable-native-access=ALL-UNNAMED`
        - `--sun-misc-unsafe-memory-access=allow`
    - Arguments:
        - `helloWorld.lua`