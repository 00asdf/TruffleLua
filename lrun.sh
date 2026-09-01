#! /bin/bash

CLASSPATH=$(mx classpath LAUNCHER)
java \
 --add-opens=org.graalvm.truffle/com.oracle.truffle.api.object=at.jku.ssw.lua \
 --enable-native-access=org.graalvm.truffle \
 --sun-misc-unsafe-memory-access=allow \
 -p $CLASSPATH \
 -m at.jku.ssw.lua/at.jku.ssw.lua.launcher.Main \
 "$@"
