// The design system comes from the private design-system repo, added as a git submodule.
const { getDefaultConfig } = require('expo/metro-config');
const path = require('path');

const config = getDefaultConfig(__dirname);
config.resolver.extraNodeModules = {
  '@personal/design-system': path.join(__dirname, 'design-system/packages/design-system/src'),
};
// Only the design-system package is used; ignore its showcase app.
config.resolver.blockList = [/design-system\/apps\/.*/];
module.exports = config;
