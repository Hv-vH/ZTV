import {readFileSync} from 'node:fs';
import vm from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';

const script = readFileSync(new URL('../app/src/main/assets/player.js', import.meta.url), 'utf8');

function harness({missing = false, frameApi = true, paused = false, national = false} = {}) {
    const attributes = new Map([['poster', 'website-poster'], ['controls', '']]);
    const frames = [], animationFrames = [], observers = [], styles = new Map();
    const events = new Map(), listeners = new Map();
    const html = {style: {}, parentElement: null};
    const body = {style: {}, parentElement: html, children: []};
    const video = {style: {}, parentElement: body, controls: true, paused, muted: false, volume: 1,
        readyState: 4, videoWidth: 1280, videoHeight: 720,
        addEventListener(name, callback) { events.set(name, callback); },
        pause() { this.paused = true; },
        setAttribute: (key, value) => attributes.set(key, value),
        hasAttribute: key => attributes.has(key),
        removeAttribute: key => attributes.delete(key),
        play() { this.paused = false; return Promise.resolve(); }
    };
    if (frameApi) video.requestVideoFrameCallback = callback => frames.push(callback);
    body.children = [video, {style: {}}];
    let current = missing ? null : video;
    const context = {window: {location: {hostname: national ? 'tv.cctv.com' : 'www.cztv.com'}}, document: {
        addEventListener: (name, fn) => listeners.set(name, fn),
        removeEventListener: name => listeners.delete(name),
        querySelector: () => current,
        getElementById: id => styles.get(id),
        createElement: () => ({}),
        head: {appendChild: element => styles.set(element.id, element)},
        documentElement: html, body
    }, MutationObserver: class {
        constructor(callback) { observers.push(callback); }
        observe() {}
    }, requestAnimationFrame: callback => animationFrames.push(callback)};
    return {video, context, attributes, frames, animationFrames, observers, styles, listeners,
        fire: name => events.get(name)(),
        replace: value => {current = value;},
        run: (force = false) => vm.runInNewContext(script + '(' + force + ')', context),
        install: (page, quiet = false, session = 0) => vm.runInNewContext(
            script + '(false,' + JSON.stringify(page) + ',' + quiet + ',' + session + ')', context)};
}

test('a navigation cannot restyle or report a frame from the previous station', () => {
    const h = harness();
    const location = h.context.window.location;
    Object.assign(location, {origin: 'https://www.cztv.com', pathname: '/liveTV/101', search: ''});
    const page = 'https://www.cztv.com/liveTV/106';
    assert.equal(h.install(page), null);
    assert.equal(h.context.window.__ztvPlayer, undefined);
    assert.equal(h.video.controls, true);
    assert.equal(h.frames.length, 0);
    location.pathname = '/liveTV/106/';
    assert.equal(h.install(page).state, 'pending');
    h.frames.shift()();
    assert.equal(h.install(page).state, 'playing');
});

test('a pending replay cannot accept a live page on the same channel', () => {
    const h = harness({national: true});
    const location = h.context.window.location;
    Object.assign(location, {origin: 'https://tv.cctv.com', pathname: '/live/cctv13/', search: ''});
    const query = '?stime=1792598400&etime=1792602000&type=lbacks';
    const page = location.origin + '/live/cctv13/index.shtml' + query;
    assert.equal(h.install(page), null);
    location.search = query;
    assert.equal(h.install(page).state, 'pending');
    location.origin = 'https://other.example';
    assert.equal(h.install(page), null);
});

test('a missing video stays in the loading state', () => {
    assert.equal(harness({missing: true}).run(), 'waiting');
});

test('a notice can replace the entire video element on a restricted CCTV programme', () => {
    const h = harness({national: true, missing: true});
    const url = 'https://tv.cctv.com/live/cctv8/index.shtml';
    Object.assign(h.context.window.location, {
        origin: 'https://tv.cctv.com', pathname: '/live/cctv8/', search: ''
    });
    assert.equal(h.install(url), null);
    h.styles.set('player', {innerText: '由于播出安排，暂不提供在线播放'});
    assert.equal(h.install(url).state, 'restricted');
    assert.equal(h.install(url.replace('cctv8', 'cctv1')), null);
    assert.equal(h.context.window.__ztvPlayer, undefined);
    assert.equal(h.frames.length, 0);
});

test('a previous notice stays ambiguous even when the site temporarily removes the video', () => {
    const h = frameHarness();
    h.styles.get('player').innerText = '版权限制';
    h.adapter.shift('cctv8', 0, false, 0, 3);
    h.replace(null);
    assert.equal(h.adapter.read(), null);
    const report = h.install('https://tv.cctv.com/live/cctv13/index.shtml', false, 3);
    assert.equal(report.state, 'pending');
    assert.equal(report.previousNotice, true);
});

test('a late media event under the previous notice cannot uncover or start the new channel', () => {
    const h = frameHarness();
    h.styles.get('player').innerText = '版权限制';
    h.adapter.shift('cctv8', 0, false, 0, 3);
    h.fire('loadstart');
    h.video.currentTime = 1;
    h.present();
    h.present();
    assert.equal(h.messages.length, 0);
    assert.equal(h.adapter.read().state, 'pending');
    assert.equal(h.adapter.read().previousNotice, true);
    h.video.paused = true;
    h.adapter.read();
    assert.equal(h.video.paused, true);
    h.styles.get('player').innerText = '';
    assert.equal(h.adapter.read().state, 'playing');
});

test('unpaused media with data does not uncover the player before a video frame', () => {
    const h = harness();
    assert.equal(h.run(), 'pending');
    assert.equal(h.run(), 'pending');
    assert.equal(h.frames.length, 1);
    h.frames.shift()();
    assert.equal(h.run(), 'playing');
});

test('website posters and native controls stay removed if the site restores them', () => {
    const h = harness();h.run();
    assert.equal(h.video.controls, false);
    assert.equal(h.attributes.has('poster'), false);
    h.video.controls = true;h.attributes.set('controls', '');h.attributes.set('poster', 'restored');
    h.observers[0]();
    assert.equal(h.video.controls, false);
    assert.equal(h.attributes.has('controls'), false);
    assert.equal(h.attributes.has('poster'), false);
});

test('a replacement video has to produce its own first frame', () => {
    const h = harness();h.run();h.frames.shift()();assert.equal(h.run(), 'playing');
    const replacement = {...h.video, style: {}, requestVideoFrameCallback: cb => h.frames.push(cb)};
    h.replace(replacement);
    assert.equal(h.run(), 'pending');
    h.frames.shift()();assert.equal(h.run(), 'playing');
});

test('older WebViews wait for decoded data and two rendering opportunities', () => {
    const h = harness({frameApi: false});
    h.video.readyState = 1;assert.equal(h.run(), 'pending');
    assert.equal(h.animationFrames.length, 0);
    h.video.readyState = 3;assert.equal(h.run(), 'pending');
    h.animationFrames.shift()();assert.equal(h.run(), 'pending');
    h.animationFrames.shift()();assert.equal(h.run(), 'playing');
});

test('autoplay rejection can be retried by an explicit OK action', async () => {
    const h = harness({paused: true});
    h.video.play = () => Promise.reject({name: 'NotAllowedError'});
    assert.equal(h.run(), 'pending');
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.run(), 'blocked');
    h.video.play = () => {h.video.paused = false;return Promise.resolve();};
    assert.equal(h.run(true), 'pending');
    h.frames.shift()();assert.equal(h.run(), 'playing');
});

test('a media failure takes precedence over an earlier ready frame', () => {
    const h = harness();h.run();h.frames.shift()();h.video.error = {code: 2};
    assert.equal(h.run(), 'error');
});

function nationalPlayer() {
    const h = harness({national: true});
    const win = h.context.window;
    win.playerParas = {t: 'cctv13', st: ''};
    const start = [];
    win.createLivePlayer = params => start.push({...params});
    h.styles.set('player', {innerText: ''});
    h.run();
    return {...h, start, adapter: win.__ztvPlayer};
}

test('CCTV reads the public quality options, omitting hidden or disabled entries', () => {
    const h = nationalPlayer();
    const clicks = [];
    function option(id, label, display = 'block', disabled = false) {
        const item = {id: 'resolution_item_' + id + '_player', textContent: label, style: {display},
            getAttribute: () => disabled ? 'true' : null, click: () => clicks.push(id)};
        h.styles.set(item.id, item);
        return item;
    }
    h.styles.set('player_resolution_bar_player', {children: [
        option('1080', '蓝光', 'none'), option('720', '超清 720P'), option('360', '流畅'),
        option('auto', '自动'), option('540', '高清', 'block', true), option('other', '其他')
    ]});
    h.styles.set('player_resolution_show_player', {textContent: '超清'});
    const report = h.adapter.read();
    assert.equal(report.channel, 'cctv13');
    assert.equal(report.selected, '超清');
    assert.deepEqual(JSON.parse(JSON.stringify(report.choices)), [
        {id: 'auto', label: '自动'}, {id: '720', label: '超清'}, {id: '360', label: '流畅'}
    ]);
    assert.equal(h.adapter.select('1080'), false);
    assert.equal(h.adapter.select('720'), true);
    assert.deepEqual(clicks, ['720']);
});

test('same-page channel change ignores an old frame until a new load begins', () => {
    const h = nationalPlayer();
    const oldFrame = h.frames.shift();
    assert.equal(h.adapter.shift('cctvjilu', 0), true);
    assert.deepEqual(h.start, [{t: 'cctvjilu', st: ''}]);
    oldFrame();
    assert.equal(h.adapter.read().state, 'pending');
    assert.equal(h.frames.length, 0);
    h.fire('emptied');
    assert.equal(h.adapter.read().state, 'pending');
    h.frames.shift()();
    assert.equal(h.adapter.read().state, 'playing');
    assert.equal(h.adapter.read().channel, 'cctvjilu');
});

test('an old play rejection and stale restriction cannot block the next programme', async () => {
    const h = nationalPlayer();
    h.video.paused = true;
    h.video.play = () => Promise.reject({name: 'NotAllowedError'});
    h.adapter.read();
    h.styles.get('player').innerText = '由于播出安排，暂不提供回看';
    assert.equal(h.adapter.shift('cctv1', 0), true);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.adapter.read().state, 'pending');
    h.video.paused = false;
    h.styles.get('player').innerText = '';
    h.fire('loadstart');
    assert.equal(h.adapter.read().state, 'pending');
    h.frames.shift()();
    h.frames.shift()();
    assert.equal(h.adapter.read().state, 'playing');
});

test('replay uses seconds, reads the site date and clock and can return to live', () => {
    const h = nationalPlayer();
    assert.equal(h.adapter.shift('cctv13', 1792598400), true);
    assert.deepEqual(h.start, [{t: 'cctv13', st: '1792598400'}]);
    let returns = 0;
    h.styles.set('return_to_live_player', {style: {display: 'block'}, click: () => returns++});
    h.styles.set('timeshift_text_time_player', {textContent: '00:00:06'});
    h.styles.set('timeshift_text_date_player', {textContent: '10月22日'});
    h.fire('loadstart');
    const report = h.adapter.read();
    assert.equal(report.date, '10月22日');
    assert.equal(report.clock, '00:00:06');
    assert.equal(report.shift, true);
    assert.equal(h.adapter.shift('cctv13', 0), true);
    assert.equal(returns, 1);
});

test('missing public controls and invalid shifts fail closed', () => {
    const h = nationalPlayer();
    assert.equal(h.adapter.shift('cctv1', -1), false);
    assert.equal(h.adapter.shift('not-a-channel', 0), false);
    assert.equal(h.adapter.shift('cctv1', 1.5), false);
    delete h.context.window.createLivePlayer;
    assert.equal(h.adapter.shift('cctv13', 30), false);
    assert.equal(h.start.length, 0);
    const local = harness();
    local.run();
    assert.equal(local.context.window.__ztvPlayer.shift('cctv13', 30), false);
});

test('publisher restrictions override waiting and never trigger channel fallback', () => {
    const h = nationalPlayer();
    h.styles.get('player').innerText = '由于播出安排，暂不提供回看';
    assert.equal(h.adapter.read().state, 'restricted');
    assert.equal(h.start.length, 0);
});

test('provider refusal without a media load is reported and parked until the next user action', () => {
    const h = nationalPlayer();
    assert.equal(h.adapter.shift('cctv8', 0), true);
    h.styles.get('player').innerText = '由于播出安排，暂不提供播放';
    assert.equal(h.adapter.read().state, 'restricted');
    h.adapter.park(true);
    assert.equal(h.video.paused, true);
    let paused = false;
    h.listeners.get('play')({target: {tagName: 'VIDEO', pause() { paused = true; }}});
    assert.equal(paused, true);
    assert.equal(h.start.length, 1);
    assert.equal(h.adapter.shift('cctv1', 0), true);
    assert.equal(h.listeners.has('play'), false);
    assert.equal(h.adapter.read().state, 'pending');
    h.styles.get('player').innerText = '';
    h.fire('loadstart');
    h.adapter.read();
    h.frames.splice(0).forEach(callback => callback());
    assert.equal(h.adapter.read().state, 'playing');
});

test('pause is intentional and a status poll will not restart playback', () => {
    const h = nationalPlayer();
    h.frames.shift()();
    h.adapter.toggle(true);
    assert.equal(h.adapter.read().state, 'paused');
    assert.equal(h.video.paused, true);
    h.adapter.toggle(false);
    assert.equal(h.adapter.read().state, 'playing');
});

test('a paused replay suppresses a late play event, including from a replacement element', () => {
    const h = nationalPlayer();
    h.adapter.toggle(true);
    assert.equal(h.video.muted, false);
    const late = {tagName: 'VIDEO', paused: false, pause() { this.paused = true; }};
    h.listeners.get('play')({target: late});
    assert.equal(late.paused, true);
    assert.equal(h.video.paused, true);
    assert.equal(h.adapter.read().state, 'paused');
    h.adapter.toggle(false);
    assert.equal(h.listeners.has('play'), false);
    assert.equal(h.video.paused, false);
    assert.equal(h.video.muted, false);
});

test('pausing and parking do not persist a zero volume in the broadcaster player', () => {
    const h = nationalPlayer();
    const changes = [];
    Object.defineProperty(h.video, 'muted', {get: () => false, set: value => changes.push(value)});
    h.video.volume = 0.42;
    h.adapter.toggle(true);
    h.adapter.toggle(false);
    h.adapter.park(true);
    h.adapter.park(false);
    assert.deepEqual(changes, []);
    assert.equal(h.video.volume, 0.42);
});

test('a late zero-volume setting is repaired for active TV video, never while parked', () => {
    const h = nationalPlayer();
    h.video.muted = true;
    h.video.volume = 0;
    h.frames.shift()();
    assert.equal(h.adapter.read().state, 'playing');
    assert.equal(h.video.muted, false);
    assert.equal(h.video.volume, 0.5);
    h.video.volume = 0.33;
    h.adapter.read();
    assert.equal(h.video.volume, 0.33);
    h.adapter.toggle(true);
    h.video.muted = true;
    h.video.volume = 0;
    assert.equal(h.adapter.read().state, 'paused');
    assert.equal(h.video.muted, true);
    assert.equal(h.video.volume, 0);
});

test('a persistent notice is ambiguous until the new programme has its own result', () => {
    const h = nationalPlayer();
    h.styles.get('player').innerText = '版权原因，暂时无法播放';
    assert.equal(h.adapter.read().state, 'restricted');
    h.adapter.shift('cctv8', 1792598400);
    const waiting = h.adapter.read();
    assert.equal(waiting.state, 'pending');
    assert.equal(waiting.previousNotice, true);
    h.styles.get('player').innerText = '';
    assert.ok(!h.adapter.read().previousNotice);
    h.styles.get('player').innerText = '由于播出安排，暂不提供回看';
    assert.equal(h.adapter.read().state, 'restricted');
});

test('a visible rights notice prevents an autoplay attempt before the native reply', () => {
    const h = nationalPlayer();
    h.video.paused = true;
    let attempts = 0;
    h.video.play = () => { ++attempts; return Promise.resolve(); };
    h.styles.get('player').innerText = '由于播出安排，暂不提供播放';
    assert.equal(h.adapter.read().state, 'restricted');
    assert.equal(attempts, 0);
});

test('old video frames and promise callbacks cannot complete an interrupted channel change', async () => {
    const h = nationalPlayer();
    h.video.paused = true;
    let reject;
    h.video.play = () => new Promise((_, fail) => { reject = fail; });
    h.adapter.read();
    h.adapter.shift('cctv1', 0);
    h.fire('emptied');
    h.video.paused = false;
    h.adapter.read();
    const oldCallbacks = h.frames.splice(0);
    h.adapter.shift('cctv13', 0);
    h.fire('loadstart');
    reject({name: 'NotAllowedError'});
    oldCallbacks.forEach(fn => fn());
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.adapter.read().state, 'pending');
    assert.equal(h.frames.length, 1);
    h.frames.shift()();
    assert.equal(h.adapter.read().state, 'playing');
});

test('a detached media element reports no snapshot and forces adapter reinstallation', () => {
    const h = nationalPlayer();
    h.replace(null);
    assert.equal(h.adapter.read(), null);
});

function frameHarness(quiet = false) {
    const h = harness({national: true});
    const w = h.context.window;
    const messages = [], loads = [];
    Object.assign(w.location, {origin: 'https://tv.cctv.com', pathname: '/live/cctv13/', search: ''});
    w.playerParas = {t: 'cctv13', st: ''};
    w.createLivePlayer = params => loads.push({...params});
    w.VeluneFrame = {postMessage: data => messages.push(data)};
    h.styles.set('player', {innerText: ''});
    h.video.currentTime = 0;
    h.install(w.location.origin + '/live/cctv13/index.shtml', quiet, 2);
    const present = (t = h.video.currentTime) => h.frames.shift()(0, {width: 1280, height: 720, mediaTime: t});
    return {...h, w, adapter: w.__ztvPlayer, messages, present, loads};
}

test('audio and dropped frames do not uncover the video, two rendered frames can rescue a late callback', () => {
    const h = frameHarness();
    h.video.currentTime = 2;
    assert.equal(h.adapter.read().state, 'pending');
    h.video.getVideoPlaybackQuality = () => ({totalVideoFrames: 24, droppedVideoFrames: 23});
    assert.equal(h.adapter.read().state, 'pending');
    h.video.getVideoPlaybackQuality = () => ({totalVideoFrames: 26, droppedVideoFrames: 23});
    assert.equal(h.adapter.read().state, 'playing');
    assert.equal(h.messages.length, 0);
});

test('compositor can confirm the first frame before seeked, once per session', () => {
    const h = frameHarness();
    h.video.readyState = 1;
    h.video.seeking = true;
    h.present(3);
    assert.equal(h.messages.length, 0);
    assert.equal(h.adapter.read().state, 'pending');
    h.present(0.04);
    assert.equal(h.messages.length, 1);
    assert.ok(h.messages[0].startsWith('2:'));
    const frame = JSON.parse(h.messages[0].slice(2));
    assert.equal(frame.channel, 'cctv13');
    assert.equal(frame.state, 'playing');
    assert.equal(frame.width, 1280);
    h.fire('loadstart');
    h.present();
    assert.equal(h.messages.length, 1);
});

test('stale, detached, parked and restricted frames cannot send playback notifications', () => {
    for (const interrupt of [
        h => h.adapter.shift('cctv1', 0, false, 0, 4),
        h => h.replace(null),
        h => h.adapter.park(true),
        h => h.styles.get('player').innerText = '版权限制',
        h => h.video.videoWidth = 0
    ]) {
        const h = frameHarness();
        interrupt(h);
        h.present();
        assert.equal(h.messages.length, 0);
    }
});

test('a parked page resumes silently and waits for a new frame before releasing audio', () => {
    const h = frameHarness(true);
    h.present();
    assert.ok(h.video.muted);
    h.adapter.park(true);
    assert.equal(h.video.paused, true);
    assert.equal(h.adapter.resume(4), true);
    assert.equal(h.adapter.read().state, 'pending');
    assert.equal(h.video.muted, true);
    h.present();
    assert.equal(h.messages.length, 2);
    assert.ok(h.messages[1].startsWith('4:'));
    h.adapter.mute(false);
    assert.equal(h.video.muted, false);
    h.adapter.park(true);
    h.styles.get('player').innerText = '由于播出安排';
    assert.equal(h.adapter.resume(6), false);
    assert.equal(h.video.paused, true);
});

test('a pending warm page can change channels only once its media has started loading', () => {
    const h = frameHarness();
    assert.equal(h.adapter.read().canSwitch, false);
    h.fire('loadstart');
    assert.equal(h.adapter.read().canSwitch, true);
    assert.equal(h.adapter.read().state, 'pending');
    assert.equal(h.adapter.shift('cctv1', 0, false, 0, 4), true);
    assert.equal(h.adapter.read().canSwitch, false);
    h.fire('loadstart');
    h.present();
    assert.equal(h.messages.length, 0);
    h.present();
    assert.equal(h.messages.length, 1);
    assert.equal(JSON.parse(h.messages[0].slice(2)).channel, 'cctv1');
});

function bufferedReplay(ranges) {
    const h = frameHarness();
    h.styles.set('return_to_live_player', {style: {display: 'block'}});
    h.video.currentTime = 65;
    h.video.buffered = {length: ranges.length, start: i => ranges[i][0], end: i => ranges[i][1]};
    h.present();
    return h;
}

test('seeking in one buffered range uses the video directly and waits for seek completion', () => {
    for (const seconds of [-30, 30]) {
        const h = bufferedReplay([[5, 96]]);
        const data = h.adapter.read();
        assert.equal(data.before, 60000);
        assert.equal(data.after, 31000);
        assert.equal(h.adapter.shift('cctv13', 1792598400, true, seconds, 4), true);
        assert.equal(h.loads.length, 0);
        assert.equal(h.video.currentTime, 65 + seconds);
        h.video.seeking = true;
        assert.equal(h.adapter.read().state, 'pending');
        assert.equal(h.frames.length, 0);
        h.video.seeking = false;
        h.adapter.read();
        h.present();
        assert.equal(h.adapter.read().localSeek, true);
        assert.equal(h.adapter.read().state, 'playing');
        h.fire('emptied');
        assert.ok(!h.adapter.read().localSeek);
    }
});

test('buffer holes, the live edge, another station and insufficient headroom use the provider', () => {
    for (const [ranges, channel, live] of [
        [[[1, 40], [47, 97]], 'cctv13', false],
        [[[1, 65.02]], 'cctv13', false],
        [[[1, 110]], 'cctv1', false],
        [[[1, 110]], 'cctv13', true]
    ]) {
        const h = bufferedReplay(ranges);
        if (live) h.styles.get('return_to_live_player').style.display = 'none';
        assert.equal(h.adapter.shift(channel, 1792598400, true, -30, 4), true);
        assert.equal(h.video.currentTime, 65);
        assert.equal(h.loads.length, 1);
        assert.ok(!h.adapter.read().localSeek);
    }
});

test('the transition frame stays on screen until the host validates the target', () => {
    const h = bufferedReplay([[4, 100]]);
    let removed = 0, snapshots = 0;
    h.context.document.createElement = () => ({
        style: {}, getContext: () => ({drawImage: () => snapshots++}), remove: () => removed++
    });
    h.context.document.body.appendChild = () => {};
    h.adapter.shift('cctv13', 1792598400, true, 30, 4);
    assert.equal(snapshots, 1);
    h.adapter.read();
    h.present();
    assert.equal(removed, 0);
    h.adapter.reveal();
    h.adapter.reveal();
    assert.equal(removed, 1);
});
