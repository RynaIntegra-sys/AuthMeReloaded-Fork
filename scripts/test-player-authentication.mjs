import mc from 'minecraft-protocol';
import nbt from 'prismarine-nbt';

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

function encodeVarInt(value) {
  const bytes = [];
  do {
    let byte = value & 0x7f;
    value >>>= 7;
    if (value !== 0) byte |= 0x80;
    bytes.push(byte);
  } while (value !== 0);
  return Buffer.from(bytes);
}

function encodeString(value) {
  const data = Buffer.from(value, 'utf8');
  return Buffer.concat([encodeVarInt(data.length), data]);
}

function createDialogResponse(fields) {
  // custom_click_action carries a VarInt-length-prefixed anonymous NBT
  // compound. prismarine-nbt writes a named root, so remove its two-byte
  // root-name length after serialization (the root name is empty).
  const namedNbt = nbt.writeUncompressed(nbt.comp(Object.fromEntries(
    Object.entries(fields).map(([key, value]) => [key, nbt.string(value)]))));
  if (namedNbt[0] !== 0x0a || namedNbt.readUInt16BE(1) !== 0) {
    throw new Error('Expected an empty-name NBT compound for the dialog response');
  }
  return Buffer.concat([namedNbt.subarray(0, 1), namedNbt.subarray(3)]);
}

function writeDialogResponse(client, dialogResponse) {
  // minecraft-data currently models this field as optional anonymousNbt,
  // which writes a presence boolean. Vanilla's wire format instead uses a
  // VarInt byte length followed by the unnamed NBT payload.
  const nbtPayload = createDialogResponse(dialogResponse.fields);
  const packet = Buffer.concat([
    Buffer.from([0x08]), // configuration-state custom_click_action in 1.21.11
    encodeString(dialogResponse.id),
    encodeVarInt(nbtPayload.length),
    nbtPayload
  ]);
  client.writeRaw(packet);
}

function connect(dialogResponse) {
  return new Promise((resolve, reject) => {
    const client = mc.createClient({ host, port, username, auth: 'offline', version: '1.21.11' });
    const session = {
      client,
      messages: [],
      packetTrace: [],
      joined: false,
      responseSent: false,
      disconnectReason: null
    };
    const finish = () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve(session);
    };
    const fail = error => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      reject(error);
    };
    let settled = false;
    const timer = setTimeout(() => {
      client.end('test timeout');
      fail(new Error('Timed out waiting for the Minecraft client to complete the dialog/login flow at ' +
        host + ':' + port + '. Packet trace: ' + session.packetTrace.join(', ')));
    }, timeoutMs);

    client.on('packet', (data, metadata) => {
      const detail = metadata.name === 'show_dialog' ? ':' + JSON.stringify(data).slice(0, 3000) : '';
      session.packetTrace.push('<-' + metadata.state + '.' + metadata.name + detail);

      if (metadata.name === 'disconnect') {
        try {
          session.disconnectReason = flatten(nbt.simplify(data.reason)) || JSON.stringify(data.reason);
        } catch {
          session.disconnectReason = String(data.reason ?? 'server disconnected');
        }
      }

      // AuthMe's pre-join registration/login UI is a Minecraft dialog, not a
      // chat prompt. Submit the same fields a player enters in the dialog so
      // the server can finish the configuration phase.
      if (metadata.name === 'show_dialog' && !session.responseSent) {
        session.responseSent = true;
        session.packetTrace.push('->configuration.custom_click_action(' + dialogResponse.id + ')');
        writeDialogResponse(client, dialogResponse);
      }
    });

    const onMessage = packet => {
      try {
        const value = typeof packet.content === 'string' ? JSON.parse(packet.content) : packet.content;
        const message = flatten(value);
        if (message) session.messages.push(message);
      } catch {
        if (typeof packet.content === 'string') session.messages.push(packet.content);
      }
    };
    client.on('systemChat', onMessage);
    client.on('playerChat', packet => {
      if (packet.plainMessage) session.messages.push(packet.plainMessage);
      else if (packet.message) session.messages.push(packet.message);
    });
    client.once('playerJoin', () => {
      session.joined = true;
      finish();
    });
    client.once('error', fail);
    client.once('end', reason => {
      if (session.responseSent) {
        session.disconnectReason ??= String(reason ?? 'connection closed');
        finish();
      } else {
        fail(new Error('Minecraft connection closed before AuthMe displayed its dialog: ' +
          String(reason ?? 'no reason') + '. Packet trace: ' + session.packetTrace.join(', ')));
      }
    });
  });
}

async function waitForMessage(session, pattern, label) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const matchingMessage = session.messages.find(message => pattern.test(message));
    if (matchingMessage) return matchingMessage;
    await sleep(100);
  }
  throw new Error('Timed out waiting for ' + label + '. Messages: ' + session.messages.join(' | '));
}

async function waitForDisconnect(session, label) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (session.disconnectReason) return session.disconnectReason;
    await sleep(100);
  }
  throw new Error('Expected the server to disconnect the client after ' + label +
    ', but it remained connected. Messages: ' + session.messages.join(' | '));
}

let registration;
try {
  registration = await connect({
    id: 'authme:prejoin-register/submit',
    fields: { password, confirm: password }
  });
  if (!registration.joined) {
    throw new Error('Registration dialog was submitted but the client did not join: ' + registration.disconnectReason);
  }
  // Keep the player connected until the asynchronous registration process has persisted
  // the account and sent its success message. Disconnecting at playerJoin races that work.
  await waitForMessage(registration, /successfully registered/i, 'registration success');
  registration.client.end('registration complete');

  const rejectedLogin = await connect({
    id: 'authme:prejoin-login/submit',
    fields: { password: 'incorrect-e2e-password' }
  });
  const rejection = rejectedLogin.disconnectReason ?? await waitForDisconnect(rejectedLogin, 'incorrect password');
  if (!/wrong password/i.test(rejection)) {
    throw new Error('Incorrect password was not rejected with the expected message. Server response: ' + rejection);
  }
  rejectedLogin.client.end('incorrect password rejected');
  await sleep(1000);

  const successfulLogin = await connect({
    id: 'authme:prejoin-login/submit',
    fields: { password }
  });
  try {
    if (!successfulLogin.joined) {
      throw new Error('Correct password was rejected: ' + successfulLogin.disconnectReason);
    }
    // A successful pre-join password check allows the client into play state.
    // The shell wrapper verifies the server-side login log after this flow completes.
    console.log('PASS: real protocol client registered, rejected an incorrect password, and logged in');
  } finally {
    successfulLogin.client.end('test complete');
  }
} finally {
  if (registration) registration.client.end('test cleanup');
}
