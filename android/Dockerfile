# Reproducible APK build:  docker build -o out .   -> out/CinemaHome.apk
FROM gradle:8.7-jdk17 AS build
ENV ANDROID_HOME=/opt/android
RUN apt-get update && apt-get install -y --no-install-recommends unzip wget && rm -rf /var/lib/apt/lists/* \
 && mkdir -p $ANDROID_HOME/cmdline-tools \
 && wget -q https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -O /tmp/clt.zip \
 && unzip -q /tmp/clt.zip -d $ANDROID_HOME/cmdline-tools && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest \
 && yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses >/dev/null \
 && $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-34" "build-tools;34.0.0" >/dev/null
WORKDIR /src
COPY . .
RUN gradle --no-daemon -q assembleRelease
FROM scratch
COPY --from=build /src/app/build/outputs/apk/release/app-release.apk /CinemaHome.apk
