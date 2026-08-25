suite = {
    "mxversion": "5.0.0",
    "name": "trufflelua",
    "version": "1.0.0",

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

        "TRUFFLE_DSL_PROCESSOR": {
            "urls": ["https://repo1.maven.org/maven2/org/graalvm/truffle/truffle-dsl-processor/25.0.4/truffle-dsl-processor-25.0.4.jar"],
            "sha1": "3a65bbea380f245d109b4ac66e2a094be54324ac",
        },

        "POLYGLOT": {
            "urls": ["https://repo1.maven.org/maven2/org/graalvm/polyglot/polyglot/25.0.4/polyglot-25.0.4.jar"],
            "sha1": "f9e303d2cc47d91446bb733afa83701689caac1b",
        },
        "TRUFFLE_API": {
            "urls": ["https://repo1.maven.org/maven2/org/graalvm/truffle/truffle-api/25.0.4/truffle-api-25.0.4.jar"],
            "sha1": "56088bcea6520fbaa6afccf4bafbef14ebefc6a4",
        },
        "TRUFFLE_RUNTIME": {
            "urls": ["https://repo1.maven.org/maven2/org/graalvm/truffle/truffle-runtime/25.0.4/truffle-runtime-25.0.4.jar"],
            "sha1": "e3441fb01ff2b514ddd1fe234cd196a7ab6261de",
        },
        "TRUFFLE_COMPILER": {
            "urls": ["https://repo1.maven.org/maven2/org/graalvm/truffle/truffle-compiler/25.0.4/truffle-compiler-25.0.4.jar"],
            "sha1": "3e31ddbe45dfd89fae69c1e21f9735baa2a337ec",
        },
        "GRAALVM_NATIVEIMAGE": {
            "urls": ["https://repo1.maven.org/maven2/org/graalvm/sdk/nativeimage/25.0.4/nativeimage-25.0.4.jar"],
            "sha1": "73acdb910dcdd3ba971b0317a65a07b2566c6a3d",
        },
        "GRAAL_COLLECTIONS": {
            "urls": ["https://repo1.maven.org/maven2/org/graalvm/sdk/collections/25.0.4/collections-25.0.4.jar"],
            "sha1": "9815551d102a1d0bd151eb87d5ccad93e7edbdb2",
        },
    },

    "projects": {
        "lualanguage": {
            "sourceDirs": ["src/main/java"],
            "testDirs": ["src/test/java"],
            "dependencies": [
                "COMMONS_RNG_CORE",
                "COMMONS_RNG_CLIENT_API",
                "POLYGLOT",
                "TRUFFLE_API",
                "TRUFFLE_RUNTIME",
                "TRUFFLE_COMPILER",
                "GRAALVM_NATIVEIMAGE",
                "GRAAL_COLLECTIONS",
            ],
            "testDependencies": [
                "JUNIT_JUPITER",
            ],
            "javaCompliance": "25",

            "annotationProcessors": [
                "TRUFFLE_DSL_PROCESSOR",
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
                "POLYGLOT",
                "TRUFFLE_API",
                "TRUFFLE_RUNTIME",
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