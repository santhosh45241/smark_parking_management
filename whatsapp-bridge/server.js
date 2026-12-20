const fs = require('fs');
const path = require('path');
const express = require('express');
const QRCode = require('qrcode');

const PORT = Number(process.env.WA_BRIDGE_PORT || 3847);
const IS_VERCEL = Boolean(process.env.VERCEL);

function findBrowserExecutable() {
    const candidates = [
        'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
        'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
        'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
        'C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe'
    ];
    return candidates.find(p => fs.existsSync(p));
}

const { Client, LocalAuth, MessageMedia } = IS_VERCEL ? {} : require('whatsapp-web.js');

const state = {
    ready: false,
    authenticated: false,
    qrString: null,
    qrDataUrl: null,
    phoneNumber: null,
    pushName: null,
    statusText: 'Starting WhatsApp Web client...'
};

let client = null;
if (!IS_VERCEL && Client) {
    const executablePath = findBrowserExecutable();
    const puppeteerOpts = {
        headless: true,
        args: [
            '--no-sandbox',
            '--disable-setuid-sandbox',
            '--disable-dev-shm-usage',
            '--disable-gpu'
        ]
    };
    if (executablePath) {
        puppeteerOpts.executablePath = executablePath;
    }

    client = new Client({
        authStrategy: new LocalAuth({
            dataPath: path.join(__dirname, '.wwebjs_auth')
        }),
        puppeteer: puppeteerOpts
    });

    client.on('qr', async (qr) => {
        state.ready = false;
        state.authenticated = false;
        state.qrString = qr;
        state.statusText = 'Scan this QR code with WhatsApp -> Linked Devices';
        try {
            state.qrDataUrl = await QRCode.toDataURL(qr, { width: 280, margin: 1 });
        } catch (err) {
            console.error('QR generation failed:', err);
        }
    });

    client.on('authenticated', () => {
        state.authenticated = true;
        state.qrString = null;
        state.qrDataUrl = null;
        state.statusText = 'Authenticated! Finalizing WhatsApp session...';
    });

    client.on('ready', () => {
        state.ready = true;
        state.authenticated = true;
        state.qrString = null;
        state.qrDataUrl = null;
        if (client.info && client.info.wid) {
            state.phoneNumber = client.info.wid.user || null;
            state.pushName = client.info.pushname || null;
        }
        state.statusText = 'Connected as ' + (state.phoneNumber ? '+' + state.phoneNumber : 'WhatsApp User');
        console.log('WhatsApp Bridge Ready:', state.statusText);
    });

    client.on('auth_failure', (msg) => {
        state.ready = false;
        state.authenticated = false;
        state.statusText = 'Authentication failed: ' + msg;
    });

    client.on('disconnected', (reason) => {
        state.ready = false;
        state.authenticated = false;
        state.phoneNumber = null;
        state.statusText = 'Disconnected: ' + reason;
    });
}

const app = express();
app.use(express.json({ limit: '10mb' }));

const staticPublicDir = path.join(__dirname, 'public');
if (fs.existsSync(staticPublicDir)) {
    app.use(express.static(staticPublicDir));
}

app.get('/', (req, res) => {
    const file = path.join(staticPublicDir, 'index.html');
    if (fs.existsSync(file)) {
        return res.sendFile(file);
    }
    res.status(200).send('Smart Parking Lot Management System');
});

app.get('/ticket', (req, res) => {
    const file = path.join(staticPublicDir, 'ticket.html');
    if (fs.existsSync(file)) {
        return res.sendFile(file);
    }
    res.status(404).send('Ticket viewer not found');
});

app.get('/reserve', (req, res) => {
    const file = path.join(staticPublicDir, 'reserve.html');
    if (fs.existsSync(file)) {
        return res.sendFile(file);
    }
    res.status(404).send('Reservation page not found');
});

app.all('/api/health', require('./api/health'));
app.all('/api/auth', require('./api/auth'));
app.all('/api/public', require('./api/public'));
app.all('/api/portal', require('./api/portal'));

app.get('/api/qr', async (req, res) => {
    try {
        const data = String(req.query.data || 'SPLMS');
        const svg = await QRCode.toString(data, { type: 'svg', width: 220, margin: 1 });
        res.setHeader('Content-Type', 'image/svg+xml');
        res.setHeader('Cache-Control', 'public, max-age=3600');
        res.send(svg);
    } catch (err) {
        res.status(400).send('Invalid QR data');
    }
});

app.get('/status', (req, res) => {
    if (IS_VERCEL) {
        return res.json({
            ready: false,
            authenticated: false,
            mode: 'vercel-portal',
            statusText: 'Online QR Ticket Portal active. WhatsApp bridge runs locally on Windows.'
        });
    }
    res.json(state);
});

app.post('/logout', async (req, res) => {
    try {
        await client.logout();
        state.ready = false;
        state.authenticated = false;
        state.phoneNumber = null;
        state.statusText = 'Logged out';
        res.json({ ok: true });
    } catch (err) {
        res.status(500).json({ ok: false, error: err.message });
    }
});

app.post('/send', async (req, res) => {
    if (!state.ready) {
        return res.status(503).json({
            ok: false,
            error: 'WhatsApp is not linked yet. Open Settings -> Link My WhatsApp (QR) to scan once.'
        });
    }

    try {
        const { mobile, message, qrImageBase64, vehicleNumber } = req.body || {};
        let digits = String(mobile || '').replace(/[^0-9]/g, '');
        if (digits.length === 10) {
            digits = '91' + digits;
        }
        if (digits.length < 10) {
            return res.status(400).json({ ok: false, error: 'Invalid recipient mobile number' });
        }

        const numberId = await client.getNumberId(digits);
        const chatId = numberId ? numberId._serialized : `${digits}@c.us`;

        if (qrImageBase64) {
            const media = new MessageMedia(
                'image/png',
                qrImageBase64,
                `${vehicleNumber || 'parking'}_QR_Pass.png`
            );
            await client.sendMessage(chatId, media, { caption: message || '' });
        } else {
            await client.sendMessage(chatId, message || '');
        }

        res.json({
            ok: true,
            to: digits,
            from: state.phoneNumber
        });
    } catch (err) {
        console.error('Send error:', err);
        res.status(500).json({ ok: false, error: err.message });
    }
});

if (!IS_VERCEL) {
    app.listen(PORT, '127.0.0.1', () => {
        console.log(`Smart Parking WhatsApp Bridge listening on http://127.0.0.1:${PORT}`);
        client.initialize().catch(err => {
            console.error('Failed to initialize WhatsApp client:', err);
            state.statusText = 'Init error: ' + err.message;
        });
    });
}

module.exports = app;
