import { writeFileSync } from 'node:fs';

const fingerprints = [...new Set(process.argv.slice(2).map(value => value.trim().toUpperCase()))];
if (!fingerprints.length || fingerprints.some(value => !/^(?:[A-F0-9]{2}:){31}[A-F0-9]{2}$/.test(value))) {
  console.error('Provide one or more colon-separated SHA-256 certificate fingerprints.');
  process.exit(1);
}
const statement = [{
  relation: ['delegate_permission/common.handle_all_urls'],
  target: {
    namespace: 'android_app',
    package_name: 'com.itzhaydar.tidderly',
    sha256_cert_fingerprints: fingerprints
  }
}];
const file = new URL('../../web/public/android-assetlinks.json', import.meta.url);
writeFileSync(file, JSON.stringify(statement, null, 2) + '\n');
console.log('Updated the Android App Links statement. Commit it and redeploy web/.');
