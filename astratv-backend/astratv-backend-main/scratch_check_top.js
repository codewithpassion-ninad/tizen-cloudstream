const fs = require('fs');
const real = JSON.parse(fs.readFileSync('data/real_channels.json', 'utf8'));
real.forEach((c, i) => {
  console.log((i + 1) + '. ' + c.name + ' | StreamId: ' + c.streamId + ' | StreamUrl: ' + c.streamUrl);
});
