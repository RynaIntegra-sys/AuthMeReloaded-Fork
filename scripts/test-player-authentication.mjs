import mc from 'minecraft-protocol';

const host = process.env.MC_HOST ?? '127.0.0.1';
const port = Number(process.env.MC_PORT ?? 25565);
const username = process.env.MC_USERNAME ?? 'AuthMeE2E';
const password = process.env.MC_PASSWORD ?? 'e2e-StrongPass-4821';
const timeoutMs = Number(process.env.TEST_TIMEOUT_MS ?? 30000);
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

function flatten(value) {
  if (typeof value === 'string') return value;
  if (!value || typeof value !== 'object') return '';
  return (typeof value.text === 'string' ? value.text : '') +
    (Array.isArray(value.extra) ? value.extra.map(flatten).join('') : '');
}

function connect() {
  return new Promise((resolve, reject) => {
    const client = mc.createClient({ host, port, username, auth: 'offline', version: '1.21.11' });
    const messages = [];
    const packetTrace = [];
    client.on('packet', (data, metadata) => {
      const detail = metadata.name === 'show_dialog' ? ':' + JSON.stringify(data).slice(0, 3000) : '';
      packetTrace.push('<-' + metadata.state + '.' + metadata.name + detail);
    });
    const writePacket = client.write.bind(client);
    client.write = (name, params) => {
      packetTrace.push('->' + client.state + '.' + name);
      return writePacket(name, params);
    };
    const onMessage = packet => {
      try {
        const value = typeof packet.content === 'string' ? JSON.parse(packet.content) : packet.content;
        const message = flatten(value);
        if (message) messages.push(message);
      } catch {
        if (typeof packet.content === 'string') messages.push(packet.content);
      }
    };
    client.on('systemChat', onMessage);
    client.on('playerChat', packet => {
      if (packet.plainMessage) messages.push(packet.plainMessage);
      else if (packet.message) messages.push(packet.message);
    });
    let ready = false;
    const timer = setTimeout(() => {
      client.end('test timeout');
      reject(new Error('Timed out waiting for the Minecraft client to finish login/configuration at ' + host + ':' + port +
        '. Packet trace: ' + packetTrace.join(', ')));
    }, timeoutMs);
    // minecraft-protocol emits `success` for the login-success packet and
    // `playerJoin` only after the configuration phase is complete. Waiting
    // for `login` here is incorrect: that event is not emitted by clients.
    client.once('playerJoin', () => {
      ready = true;
      clearTimeout(timer);
      resolve({ client, messages });
    });
    client.once('error', error => { clearTimeout(timer); reject(error); });
    client.once('end', reason => {
      if (!ready) {
        clearTimeout(timer);
        reject(new Error('Minecraft connection closed before login completed: ' + String(reason ?? 'no reason') +
          '. Packet trace: ' + packetTrace.join(', ')));
      }
    });
  });
}

async function waitFor(messages, pattern, label) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const found = messages.find(message => pattern.test(message));
    if (found) return found;
    await sleep(200);
  }
  throw new Error('Did not receive ' + label + '. Messages: ' + messages.join(' | '));
}

async function command(client, messages, value, pattern, label) {
  const start = messages.length;
  client.chat(value);
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const found = messages.slice(start).find(message => pattern.test(message));
    if (found) return found;
    await sleep(200);
  }
  throw new Error('Command ' + value + ' did not produce ' + label +
    '. Messages: ' + messages.slice(start).join(' | '));
}

let first;
try {
  first = await connect();
  await waitFor(first.messages, /register.*password|please.*register/i, 'registration prompt');
  await command(first.client, first.messages, '/register ' + password + ' ' + password,
    /successfully registered/i, 'registration success');
  first.client.end('registration complete');
  await sleep(1500);

  const second = await connect();
  try {
    await waitFor(second.messages, /login.*password|please.*login/i, 'login prompt');
    await command(second.client, second.messages, '/login incorrect-e2e-password',
      /wrong password/i, 'wrong-password rejection');
    await command(second.client, second.messages, '/login ' + password,
      /successful login/i, 'successful login');
    console.log('PASS: real protocol client registered, rejected an incorrect password, and logged in');
  } finally {
    second.client.end('test complete');
  }
} finally {
  if (first) first.client.end('test cleanup');
}
