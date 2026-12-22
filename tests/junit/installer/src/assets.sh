# Makes the APKs that the tests install: first.apk and second.apk have the same signer, and other.apk has another one.
# base.apk needs the split extra.apk, newer.apk is this split with another version, and foreign.apk has another signer.
set -euo pipefail
work=$(mktemp -d)
for key in one two; do
  keytool -genkeypair -keystore "$work/$key.jks" -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=$key" >/dev/null 2>&1
done
make_apk() { # <file> <version code> <key> [split]
  local attributes= activity=Activity
  if [ "${4:-}" = extra ]; then
    attributes='split="extra"' activity=ListActivity
  elif [ "${4:-}" = base ]; then
    attributes='android:isSplitRequired="true"'
  fi
  cat > "$work/AndroidManifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="test.conf.installed"
    android:versionCode="$2" android:versionName="$2.0" $attributes>
  <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="29" />
  <application android:label="Installed $2" android:hasCode="false">
    <activity android:name="android.app.$activity" android:exported="true">
      <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
      </intent-filter>
    </activity>
  </application>
</manifest>
XML
  aapt2 link --manifest "$work/AndroidManifest.xml" -I "$ANDROID_JAR" -o "$work/unsigned.apk"
  apksigner sign --ks "$work/$3.jks" --ks-pass pass:android --out "$work/signed.apk" "$work/unsigned.apk"
  cp "$work/signed.apk" "$1"
}
make_apk first.apk 1 one
make_apk second.apk 2 one
make_apk other.apk 3 two
cp "$work/unsigned.apk" unsigned.apk
make_apk base.apk 1 one base
make_apk extra.apk 1 one extra
make_apk newer.apk 2 one extra
make_apk foreign.apk 1 two extra
