# Sourced by ./gw and the scripts in this folder. Sets the JDK and Android SDK
# locations for this machine unless the caller has already set them.

if [ -z "${JAVA_HOME:-}" ] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q '"17\.'; then
  for candidate in \
    /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
    /usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home; do
    if [ -x "$candidate/bin/java" ]; then
      export JAVA_HOME="$candidate"
      break
    fi
  done
fi

if [ -z "${ANDROID_HOME:-}" ]; then
  export ANDROID_HOME="$HOME/Library/Android/sdk"
fi
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

# Device serials. The lead drives the app by hand on LEAD; automated emulator
# tests from any worktree run on TEST, one run at a time (scripts/emu-test.sh).
export SETLIST_LEAD_SERIAL="emulator-5554"
export SETLIST_TEST_SERIAL="emulator-5556"
