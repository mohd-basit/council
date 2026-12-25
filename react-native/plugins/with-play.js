// Google Play build. `PLAY=1 npx expo prebuild --platform android` switches the app to its Play ID
// and signs release builds with the owner's upload key (../keys, outside every repo). Without PLAY
// the app keeps its com.local id, so the owner's phone keeps one copy of the app.
// `minSdk` raises the lowest Android version when the app's own code needs it.
const { withAppBuildGradle } = require('expo/config-plugins');

const KEYS = "new File(rootDir, '../../../../keys')";
const UPLOAD = `
        upload {
            def keys = ${KEYS}
            def pass = new File(keys, '.play-upload.pass')
            if (pass.exists()) {
                storeFile new File(keys, 'play-upload.jks')
                storePassword pass.text.trim()
                keyAlias 'upload'
                keyPassword pass.text.trim()
            }
        }`;

module.exports = function withPlay(config, { id, minSdk } = {}) {
  return withAppBuildGradle(config, (c) => {
    let g = c.modResults.contents;
    if (minSdk) g = g.replace(/minSdkVersion (rootProject\.ext\.minSdkVersion|\d+)/, `minSdkVersion ${minSdk}`);
    if (process.env.PLAY && id) {
      g = g.replace(/applicationId '[^']+'/, `applicationId '${id}'`);
      if (!g.includes('play-upload.jks')) g = g.replace(/signingConfigs \{/, `signingConfigs {${UPLOAD}`);
      // Only the release type: the debug type keeps Android's debug key.
      g = g.replace(/(release \{[\s\S]*?)signingConfig signingConfigs\.debug/, '$1signingConfig signingConfigs.upload');
    } else {
      // Back to the phone build after a Play build in the same android folder.
      g = g.replace('signingConfig signingConfigs.upload', 'signingConfig signingConfigs.debug');
    }
    c.modResults.contents = g;
    return c;
  });
};
