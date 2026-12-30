// A headless owner client for the Phase 1 verification server.
//
// Numen summons a companion for an online player, so the verification needs a real
// client connection. This bot is that owner: it connects, stays online, and relays
// commands from stdin to chat. Stdout lines are plain markers the Python driver greps.
//
// Requires mineflayer next to this script (installed into .server/tools; see
// tools/survival_regression.py, which sets NODE_PATH).

const mineflayer = require('mineflayer');
const readline = require('readline');

const host = process.env.STRATA_MC_HOST || '127.0.0.1';
const port = Number(process.env.STRATA_MC_PORT || 25590);
const username = process.env.STRATA_BOT_NAME || 'StrataOwner';
const version = process.env.STRATA_MC_VERSION || '1.21.11';
const quiet = process.env.STRATA_BOT_QUIET === '1';

const bot = mineflayer.createBot({ host, port, username, version, auth: 'offline' });

function out(line) {
    process.stdout.write(line + '\n');
}

bot.on('spawn', () => {
    out(`BOT_SPAWNED ${username} at ${bot.entity.position}`);
});

bot.on('messagestr', (message) => {
    const text = String(message);
    if (!quiet || text.includes('[strata]') || text.includes('Strata')) {
        out(`BOT_MSG ${text}`);
    }
});

bot.on('message', (message, position) => {
    // Components with a click action can carry data the visible text truncates. Numen
    // shows a token's prefix in chat and puts the full secret in a copy-to-clipboard
    // click event, so surface it here.
    const queue = [message?.json ?? message];
    const seen = new Set();
    while (queue.length > 0) {
        const node = queue.shift();
        if (!node || typeof node !== 'object' || seen.has(node)) continue;
        seen.add(node);
        for (const [key, value] of Object.entries(node)) {
            if ((key === 'clickEvent' || key === 'click_event') && value && typeof value === 'object') {
                const action = value.action ?? value.type;
                if (action === 'copy_to_clipboard' || action === 'copyToClipboard') {
                    out(`BOT_CLIPBOARD ${value.value ?? value.contents ?? ''}`);
                }
            }
            if (key === 'with' || key === 'extra' || key === 'children') {
                for (const child of Array.isArray(value) ? value : [value]) queue.push(child);
            }
        }
    }
});

bot.on('playerJoined', (player) => {
    out(`BOT_PLAYER_JOINED ${player.username}`);
});

bot.on('error', (error) => {
    out(`BOT_ERROR ${error.message}`);
});

bot.on('kicked', (reason) => {
    out(`BOT_KICKED ${JSON.stringify(reason)}`);
});

bot.on('end', (reason) => {
    out(`BOT_END ${reason}`);
    process.exit(0);
});

const rl = readline.createInterface({ input: process.stdin, terminal: false });
rl.on('line', (line) => {
    const command = line.trim();
    if (!command) return;
    if (command === '__quit__') {
        bot.quit();
        return;
    }
    out(`BOT_SEND ${command}`);
    bot.chat(command);
});
