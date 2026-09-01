#! /bin/bash

CLASSPATH=$(mx classpath LAUNCHER)
mx build --dependencies LAUNCHER && \
native-image \
 --add-opens=org.graalvm.truffle/com.oracle.truffle.api.object=at.jku.ssw.lua \
 --enable-native-access=org.graalvm.truffle \
 --sun-misc-unsafe-memory-access=allow \
 -p $CLASSPATH \
 -H:+ReportExceptionStackTraces \
 -m at.jku.ssw.lua/at.jku.ssw.lua.launcher.Main \
 -o out/dists/luanative
