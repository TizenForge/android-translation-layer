# The manifest and the resource table of every Tizen app that ATL shows to a launcher as an Android package.
# android.atl.AtlTizenApps replaces the package name, the label and the file of the icon.
{
  host,
  sdk,
  ...
}:
let
  pkgs = host;
  manifest = pkgs.writeText "AndroidManifest.xml" ''
    <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="atl.tizen" android:versionCode="1" android:versionName="1">
      <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="31"/>
      <application android:hasCode="false" android:icon="@drawable/icon">
        <activity android:name=".TizenActivity" android:exported="true">
          <intent-filter>
            <action android:name="android.intent.action.MAIN"/>
            <category android:name="android.intent.category.DEFAULT"/>
            <category android:name="android.intent.category.LEANBACK_LAUNCHER"/>
          </intent-filter>
        </activity>
      </application>
    </manifest>
  '';
in
pkgs.runCommand "tizen-app.apk"
  {
    nativeBuildInputs = [
      pkgs.aapt
      pkgs.imagemagick
    ];
  }
  ''
    mkdir -p res/drawable-nodpi res/xml
    # The metadata of the inputs of com.android.server.tv.AtlTvInputManagerService.
    echo '<tv-input/>' > res/xml/tv_input.xml
    magick -size 1x1 xc:none PNG32:res/drawable-nodpi/icon.png
    aapt2 compile --dir res -o res.zip
    aapt2 link --manifest ${manifest} -I ${sdk}/android.jar -o $out res.zip
  ''
