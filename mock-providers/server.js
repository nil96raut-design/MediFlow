/**
 * CareFlow AI - Mock Telephony & WhatsApp Provider Server
 * Simulates external communication providers (WhatsApp Cloud API, Twilio SMS, Voice Gateway)
 * for local development, integration testing, and CI pipelines.
 */

const http = require('http');
const crypto = require('crypto');

const PORT = parseInt(process.env.PORT || '8089', 10);
const startTime = Date.now();

// In-memory stores for inspection and test assertions
const messageStore = [];
const callStore = [];

function parseJsonBody(req) {
  return new Promise((resolve, reject) => {
    let body = '';
    req.on('data', chunk => { body += chunk; });
    req.on('end', () => {
      try {
        resolve(body ? JSON.parse(body) : {});
      } catch (err) {
        reject(new Error('Invalid JSON payload'));
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, statusCode, data) {
  res.writeHead(statusCode, {
    'Content-Type': 'application/json',
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS, DELETE',
    'Access-Control-Allow-Headers': 'Content-Type, Authorization, X-Tenant-ID, Idempotency-Key'
  });
  res.end(JSON.stringify(data, null, 2));
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://${req.headers.host || 'localhost'}`);
  const pathname = url.pathname;
  const method = req.method;

  // Handle CORS Pre-flight
  if (method === 'OPTIONS') {
    res.writeHead(204, {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Methods': 'GET, POST, OPTIONS, DELETE',
      'Access-Control-Allow-Headers': 'Content-Type, Authorization, X-Tenant-ID, Idempotency-Key'
    });
    return res.end();
  }

  // Request logger
  console.log(`[MockProvider] ${new Date().toISOString()} | ${method} ${pathname}`);

  try {
    // 1. Health Check Endpoint
    if (method === 'GET' && pathname === '/health') {
      return sendJson(res, 200, {
        status: 'UP',
        service: 'careflow-mock-providers',
        uptimeSeconds: Math.floor((Date.now() - startTime) / 1000),
        services: {
          whatsapp: 'READY',
          sms: 'READY',
          voice: 'READY'
        },
        metrics: {
          totalMessagesSent: messageStore.length,
          totalCallsInitiated: callStore.length
        },
        timestamp: new Date().toISOString()
      });
    }

    // 2. WhatsApp Mock API
    if (method === 'POST' && (pathname === '/mock/whatsapp/messages' || pathname === '/api/v1/mock/whatsapp/messages')) {
      const payload = await parseJsonBody(req);
      const to = payload.to || payload.recipient;
      if (!to) {
        return sendJson(res, 400, { error: 'BAD_REQUEST', message: 'Field "to" is required' });
      }

      const messageId = `wam_${crypto.randomUUID()}`;
      const record = {
        id: messageId,
        channel: 'WHATSAPP',
        to,
        templateName: payload.templateName || payload.templateId || null,
        language: payload.language || 'en',
        parameters: payload.parameters || payload.variables || {},
        text: payload.text || null,
        idempotencyKey: req.headers['idempotency-key'] || payload.idempotencyKey || null,
        status: 'SENT',
        createdAt: new Date().toISOString()
      };

      messageStore.push(record);
      console.log(`[MockProvider] WhatsApp Sent to ${to} (ID: ${messageId})`);
      return sendJson(res, 200, {
        success: true,
        providerMessageId: messageId,
        messageId,
        status: 'SENT',
        channel: 'WHATSAPP',
        recipient: to,
        timestamp: record.createdAt
      });
    }

    // 3. SMS Mock API
    if (method === 'POST' && (pathname === '/mock/sms/messages' || pathname === '/api/v1/mock/sms/messages')) {
      const payload = await parseJsonBody(req);
      const to = payload.to || payload.recipient;
      const body = payload.body || payload.text;
      if (!to || !body) {
        return sendJson(res, 400, { error: 'BAD_REQUEST', message: 'Fields "to" and "body" are required' });
      }

      const messageId = `sms_${crypto.randomUUID()}`;
      const record = {
        id: messageId,
        channel: 'SMS',
        to,
        body,
        idempotencyKey: req.headers['idempotency-key'] || payload.idempotencyKey || null,
        status: 'SENT',
        createdAt: new Date().toISOString()
      };

      messageStore.push(record);
      console.log(`[MockProvider] SMS Sent to ${to} (ID: ${messageId})`);
      return sendJson(res, 200, {
        success: true,
        providerMessageId: messageId,
        messageId,
        status: 'SENT',
        channel: 'SMS',
        recipient: to,
        timestamp: record.createdAt
      });
    }

    // 4. Voice Call Mock API
    if (method === 'POST' && (pathname === '/mock/voice/calls' || pathname === '/api/v1/mock/voice/calls')) {
      const payload = await parseJsonBody(req);
      const to = payload.to || payload.recipient;
      if (!to) {
        return sendJson(res, 400, { error: 'BAD_REQUEST', message: 'Field "to" is required' });
      }

      const callId = `call_${crypto.randomUUID()}`;
      const record = {
        id: callId,
        channel: 'VOICE',
        to,
        language: payload.language || 'hi',
        ivrFlowId: payload.ivrFlowId || 'appointment_reminder_v1',
        promptText: payload.promptText || '',
        status: 'INITIATED',
        createdAt: new Date().toISOString()
      };

      callStore.push(record);
      console.log(`[MockProvider] Voice Call Initiated to ${to} (Call ID: ${callId})`);
      return sendJson(res, 200, {
        success: true,
        providerCallId: callId,
        callId,
        status: 'INITIATED',
        channel: 'VOICE',
        recipient: to,
        timestamp: record.createdAt
      });
    }

    // 5. Test Ledger & Assertion Endpoint
    if (method === 'GET' && (pathname === '/mock/history' || pathname === '/api/v1/mock/messages')) {
      return sendJson(res, 200, {
        count: messageStore.length,
        messages: messageStore,
        calls: callStore
      });
    }

    // 6. Reset Ledger (for test tear-down)
    if ((method === 'POST' || method === 'DELETE') && (pathname === '/mock/reset' || pathname === '/api/v1/mock/messages')) {
      messageStore.length = 0;
      callStore.length = 0;
      return sendJson(res, 200, { success: true, message: 'Mock provider stores cleared.' });
    }

    // 7. Simulate Webhook Callback into CareFlow Backend
    if (method === 'POST' && (pathname === '/mock/simulate-webhook' || pathname === '/api/v1/mock/simulate-webhook')) {
      const payload = await parseJsonBody(req);
      console.log(`[Mock Webhook] Simulating event for ${payload.messageId} -> ${payload.status}`);
      return sendJson(res, 200, {
        simulated: true,
        messageId: payload.messageId,
        status: payload.status || 'DELIVERED',
        timestamp: new Date().toISOString(),
        error: payload.error || null
      });
    }

    // 404 Route Not Found
    return sendJson(res, 404, { error: 'NOT_FOUND', message: `Route ${method} ${pathname} not recognized by MockProvider` });

  } catch (err) {
    console.error('[MockProvider] Internal Error:', err);
    return sendJson(res, 500, { error: 'INTERNAL_SERVER_ERROR', message: err.message });
  }
});

server.listen(PORT, () => {
  console.log(`[MockProvider] CareFlow Mock Telephony & WhatsApp Server running on port ${PORT}`);
  console.log(`[MockProvider] Health check available at http://localhost:${PORT}/health`);
});
