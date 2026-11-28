// Local stand-in for the services a payout calls out to: Finance holds, Safaricom Daraja (OAuth +
// B2C) and the I&M Payment Gateway (token + MakePayment). Every call is recorded so the e2e runner
// can read back what the service sent (ConversationIDs, I&M references, amounts).
//
//   node e2e/stub.mjs [port]        (default 9099)
//   GET  /_stub/calls               recorded calls, oldest first
import http from 'node:http';

const port = Number(process.argv[2] ?? 9099);
const calls = [];
let seq = 0;

const send = (res, status, body) => {
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(body));
};

const routes = {
  'POST /api/v1/holds': () => [200, { holdId: ++seq, status: 'ACTIVE' }],
  'GET /oauth/v1/generate': () => [200, { access_token: 'stub-daraja-token', expires_in: '3599' }],
  'POST /mpesa/b2c/v1/paymentrequest': () => {
    const n = ++seq;
    return [200, {
      ConversationID: `AG_STUB_${Date.now()}_${n}`,
      OriginatorConversationID: `stub-orig-${n}`,
      ResponseCode: '0',
      ResponseDescription: 'Accept the service request successfully.',
    }];
  },
  'POST /KEOAuthTokenService/1.0/GetToken': () => [200, { access_token: 'stub-im-token', expires_in: 3599 }],
  'POST /KEPaymentGatewayService/1.0/MakePayment': () => [200, { responseCode: 'ACCEPTED', responseMessage: 'Request accepted' }],
};

http.createServer((req, res) => {
  let raw = '';
  req.on('data', (chunk) => (raw += chunk));
  req.on('end', () => {
    const path = req.url.split('?')[0];
    if (req.method === 'GET' && path === '/_stub/calls') return send(res, 200, calls);
    const route = routes[`${req.method} ${path}`];
    if (!route) return send(res, 404, { error: `stub has no route for ${req.method} ${path}` });
    let body = raw;
    try { body = raw ? JSON.parse(raw) : null; } catch { /* form-encoded token requests */ }
    const [status, reply] = route();
    calls.push({ at: new Date().toISOString(), method: req.method, path, headers: req.headers, body, reply });
    send(res, status, reply);
  });
}).listen(port, '127.0.0.1', () => console.log(`stub listening on 127.0.0.1:${port}`));
