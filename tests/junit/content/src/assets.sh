# Makes the APKs of the other Android apps that the tests of implicit intents see: a player and a player with a higher priority.
set -euo pipefail
work=$(mktemp -d)
keytool -genkeypair -keystore "$work/key.jks" -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=content" >/dev/null 2>&1
make_player() { # <file> <package> <activity> [priority]
  local priority=""
  if [ -n "${4:-}" ]; then
    priority="android:priority=\"$4\""
  fi
  cat > "$work/AndroidManifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$2" android:versionCode="1" android:versionName="1.0">
  <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="29" />
  <application android:label="$3" android:hasCode="false">
    <activity android:name="$3" android:exported="true">
      <intent-filter $priority>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:mimeType="video/*" />
      </intent-filter>
      <intent-filter>
        <action android:name="android.intent.action.SEND" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:mimeType="text/plain" />
      </intent-filter>
      <intent-filter>
        <action android:name="android.intent.action.OPEN_DOCUMENT" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:mimeType="*/*" />
      </intent-filter>
    </activity>
  </application>
</manifest>
XML
  aapt2 link --manifest "$work/AndroidManifest.xml" -I "$ANDROID_JAR" -o "$work/unsigned.apk"
  apksigner sign --ks "$work/key.jks" --ks-pass pass:android --out "$work/signed.apk" "$work/unsigned.apk"
  cp "$work/signed.apk" "$1"
}
make_player player.apk test.conf.player test.conf.player.PlayerActivity
make_player player-high.apk test.conf.player2 test.conf.player2.PlayerActivity 5
