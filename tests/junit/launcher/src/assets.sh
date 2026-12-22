# Makes peer.apk, another Android app of the TV.
set -euo pipefail
work=$(mktemp -d)
keytool -genkeypair -keystore "$work/key.jks" -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=peer" >/dev/null 2>&1
cat > "$work/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.example.peer" android:versionCode="1" android:versionName="1.0">
  <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="29" />
  <application android:label="Peer" android:hasCode="false">
    <activity android:name=".Open" android:exported="true">
      <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:scheme="example" />
        <data android:scheme="content" />
      </intent-filter>
    </activity>
    <activity android:name=".Guarded" android:exported="true" android:permission="org.example.peer.OPEN" />
    <activity android:name=".Hidden" android:exported="false" />
    <service android:name=".Plugin" android:exported="true">
      <intent-filter>
        <action android:name="org.example.PLUGIN" />
      </intent-filter>
    </service>
  </application>
</manifest>
XML
aapt2 link --manifest "$work/AndroidManifest.xml" -I "$ANDROID_JAR" -o "$work/unsigned.apk"
apksigner sign --ks "$work/key.jks" --ks-pass pass:android --out "$work/peer.apk" "$work/unsigned.apk"
cp "$work/peer.apk" peer.apk
