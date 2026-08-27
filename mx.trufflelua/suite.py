suite = {
    "mxversion": "5.0.0",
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
        "COMMONS_RNG_CORE": {
            "urls": ["https://repo1.maven.org/maven2/org/apache/commons/commons-rng-core/1.7/commons-rng-core-1.7.jar"],
            "sha1": "f8939babfca87fd2d53e1696dcddb4ba7fa225c6",
        },
        "COMMONS_RNG_CLIENT_API": {
            "urls": ["https://repo1.maven.org/maven2/org/apache/commons/commons-rng-client-api/1.7/commons-rng-client-api-1.7.jar"],
            "sha1": "8696ab481c17713fb4952891c37b5f93a2089007",
        },

        "JUNIT_JUPITER": {
            "urls": ["https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter/5.14.0/junit-jupiter-5.14.0.jar"],
            "sha1": "0df30c385c7c8ea0e74e3b63d8c6c0fc2b0ecb55",
        },
    },

    "projects": {
        "lualanguage": {
            "sourceDirs": ["src/main/java"],
            "testDirs": ["src/test/java"],
            "dependencies": [
                "COMMONS_RNG_CORE",
                "COMMONS_RNG_CLIENT_API",
                "sdk:POLYGLOT",
                "truffle:TRUFFLE_API",
                "truffle:TRUFFLE_RUNTIME",
            ],
            "testDependencies": [
                "JUNIT_JUPITER",
            ],
            "javaCompliance": "25",

            "annotationProcessors": [
                "truffle:TRUFFLE_DSL_PROCESSOR",
            ],

            #"javaProperties": {
            #    "javac.extraArgs": [
            #        "--add-exports=org.graalvm.truffle/com.oracle.truffle.object=at.jku.ssw.lua.lualanguage"
            #    ]
            #},
        },

        "lualauncher": {
            "sourceDirs": ["src/main/java"],
            "dependencies": [
                "lualanguage",
                "sdk:POLYGLOT",
                "truffle:TRUFFLE_API",
                "truffle:TRUFFLE_RUNTIME",
            ],
            "javaCompliance": "25",
            "mainClass": "at.jku.ssw.lua.launcher.Main",
        },
    },

    "distributions": {
        "TRUFFLELUA_LAUNCHER": {
            "path": "out/dists/trufflelua-launcher.jar",
            "subDir": "",
            "dependencies": [
                "lualanguage",
                "lualauncher",
            ],
            "mainClass": "at.jku.ssw.lua.launcher.Main",
            "manifestEntries": {
                "Multi-Release": "true",
            },
        },
    },
}