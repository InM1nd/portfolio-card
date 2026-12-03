const QR = require('qrcode'), fs = require('fs'), dir = process.argv[2]
const vcard = ['BEGIN:VCARD','VERSION:3.0','N:Zabolotnyi;Oleksandr;;;','FN:Oleksandr Zabolotnyi','TITLE:Full-stack product engineer',
  'EMAIL:iamzabolotnyi@gmail.com','URL:https://inm1nd.vercel.app','X-SOCIALPROFILE;TYPE=linkedin:https://www.linkedin.com/in/oleksandr-zabolotnyi1/',
  'ADR:;;;Vienna;;;Austria','END:VCARD'].join('\r\n')
const all = { site: 'https://inm1nd.vercel.app', linkedin: 'https://www.linkedin.com/in/oleksandr-zabolotnyi1/', contact: vcard }
for (const [k, v] of Object.entries(all))
  QR.toString(v, { type: 'svg', errorCorrectionLevel: 'M', margin: 1, color: { dark: '#1A1A1AFF', light: '#FFFFFFFF' } })
    .then((s) => { fs.writeFileSync(`${dir}/qr-${k}.svg`, s); console.log(k, s.length) })
