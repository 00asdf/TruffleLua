suite = {
    "mxversion": "7.79.3",
    "name": "trufflelua",
    "version": "1.0.0",

    "imports": {
        "suites": [
            {
                "name": "truffle",
                "subdir": True,
                "version": "172325bd930b3f26e3eff6962d122e5be925d8ea",
                "urls": [{"url": "https://github.com/oracle/graal", "kind": "git"}],
            },
            {
                "name": "sdk",
                "subdir": True,
                "version": "172325bd930b3f26e3eff6962d122e5be925d8ea",
                "urls": [{"url": "https://github.com/oracle/graal", "kind": "git"}],
            },
        ]
    },

    "libraries": {
        "JUNIT_JUPITER": {
            "urls": ["https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter/5.14.0/junit-jupiter-5.14.0.jar"],
            "digest" : "sha256:a89501c76e91abfdc08201acdaaae681d5c8d59b62f375d5929b6681a0118f43",
        },
    },

    "projects": {
        "lualanguage": {
            "sourceDirs": ["src/main/java"],
            "testDirs": ["src/test/java"],
            "dependencies": [
                "sdk:POLYGLOT",
                "truffle:TRUFFLE_API",
                "truffle:TRUFFLE_RUNTIME",
            ],
            "testDependencies": [
                "JUNIT_JUPITER",
            ],
            "javaCompliance": "25+",

            "annotationProcessors": [
                "truffle:TRUFFLE_DSL_PROCESSOR",
            ],
        },

        "lualauncher": {
            "sourceDirs": ["src/main/java"],
            "dependencies": [
                "lualanguage",
                "sdk:POLYGLOT",
                "truffle:TRUFFLE_API",
                "truffle:TRUFFLE_RUNTIME",
            ],
            "javaCompliance": "25+",
            "mainClass": "at.jku.ssw.lua.launcher.Main",
        },
    },

    "distributions": {
        "LAUNCHER": {
            "path": "out/dists/lualauncher.jar",
            "dependencies": [
                "lualanguage",
                "lualauncher",
                "sdk:POLYGLOT",
                "truffle:TRUFFLE_API",
                "truffle:TRUFFLE_RUNTIME",
            ],
            "moduleInfo": {
                "name": "at.jku.ssw.lua",
            },
            "useModulePath": True,
            "mainClass": "at.jku.ssw.lua.launcher.Main",
            # required for execution: --enable-native-access=org.graalvm.truffle --sun-misc-unsafe-memory-access=allow --add-opens=org.graalvm.truffle/com.oracle.truffle.api.object=at.jku.ssw.lua
        },
    },
}