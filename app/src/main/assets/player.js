(function(forcePlay, expectedPage) {
    // This adapter only works with the broadcaster's own page and HTML media controls.
    // No media URLs, cookies, authorisation or signed requests cross the WebView boundary.
    var location = window.location;
    var national = location && location.hostname === 'tv.cctv.com';
    if (expectedPage) {
        // WebView's main thread can report a navigation before the renderer replaces the DOM.
        // Do not start, sample or restyle the previous channel in that window.
        var pathName = location.pathname;
        if (national && pathName.endsWith('/')) pathName += 'index.shtml';
        if (!national && pathName.endsWith('/')) pathName = pathName.slice(0, -1);
        if (location.origin + pathName + location.search !== expectedPage) return null;
    }
    var video = document.querySelector(national ? '#player video' : 'video');
    if (!video) return expectedPage ? null : 'waiting';

    function byId(id) { return document.getElementById(id + '_player'); }
    function textOf(id) {
        var element = byId(id);
        return element ? element.textContent.trim() : '';
    }
    function options() {
        var bar = byId('player_resolution_bar');
        var items = [];
        if (bar) {
            for (var i = 0; i < bar.children.length; i++) {
                var node = bar.children[i];
                var match = /^resolution_item_(auto|[0-9]{3,4}|4k)_player$/i.exec(node.id);
                if (!match || node.style.display === 'none' || node.getAttribute('aria-disabled') === 'true') continue;
                var label = match[1] === 'auto' ? '自动' : node.textContent.trim().split(/\s+/)[0];
                if (!label || label.length > 8) continue;
                var item = {id: match[1], label: label};
                if (match[1] === 'auto') items.unshift(item);
                else items.push(item);
            }
        }
        return items;
    }
    function select(id) {
        var choices = options();
        for (var i = 0; i < choices.length; ++i) {
            if (choices[i].id === id) {
                byId('resolution_item_' + id).click();
                return true;
            }
        }
        return false;
    }

    function restricted() {
        var panel = national && document.getElementById('player');
        return !!panel && /由于播出安排|版权限制|版权原因|暂不支持播放|暂不提供|地区无法|所在地区|仅限会员/.test(panel.innerText || '');
    }

    // Use CCTV's page player with the same public channel identifiers as its guide.
    // A fresh document remains the fallback if the public controls change.
    function shift(channel, start) {
        var params = window.playerParas;
        if (!national || !params || !/^cctv[a-z0-9]{1,12}$/.test(channel)
                || !Number.isSafeInteger(start) || start < 0) return false;
        var back = byId('return_to_live');
        var returnLive = params.t === channel && !start && back && back.style.display === 'block';
        if (!returnLive && typeof window.createLivePlayer !== 'function') return false;
        try {
            player.ignorePreviousNotice = restricted();
            player.park(false);
            player.paused = player.blocked = false;
            player.frameReady = player.frameRequested = player.playRequested = false;
            player.switching = true;
            player.epoch++;
            if (returnLive) {
                back.click();
            } else {
                params.t = channel;
                params.st = start ? String(start) : '';
                window.createLivePlayer(params);
            }
            return true;
        } catch (ignored) {
            return false;
        }
    }

    var player = window.__ztvPlayer;
    if (!player || player.video !== video) {
        if (player && player.observer && player.observer.disconnect) player.observer.disconnect();
        if (player && player.park) player.park(false);
        player = {video: video, frameReady: false, frameRequested: false,
            playRequested: false, blocked: false, paused: false, epoch: 0};
        window.__ztvPlayer = player;
        var style = document.getElementById('velune-screen');
        if (!style) {
            style = document.createElement('style');
            style.id = 'velune-screen';
            (document.head || document.documentElement).appendChild(style);
        }
        style.textContent = 'html,body{margin:0!important;padding:0!important;'
            + 'width:100%!important;height:100%!important;overflow:hidden!important;'
            + 'background:#000!important;visibility:visible!important;}'
            + 'video{position:fixed!important;left:0!important;top:0!important;'
            + 'width:100vw!important;height:100vh!important;max-width:none!important;'
            + 'max-height:none!important;object-fit:contain!important;background:#000!important;'
            + 'visibility:visible!important;z-index:2147483647!important;}'
            + 'video::-webkit-media-controls,video::-webkit-media-controls-enclosure,'
            + '#control_bar_player{display:none!important;}';
        // Some Zhejiang controls are inserted after the initial render. Keep later
        // UI siblings out of the viewport without installing a document-wide observer.
        if (!national) {
            style.textContent += 'body *{visibility:hidden!important;}body video{visibility:visible!important;}';
        }
        var path = video;
        while (path && path !== document.documentElement) {
            var parent = path.parentElement;
            if (parent && path !== document.body && !(national && parent.id === 'player')) {
                for (var i = 0; i < parent.children.length; i++) {
                    if (parent.children[i] !== path) parent.children[i].style.display = 'none';
                }
            }
            path.style.margin = '0';
            path.style.padding = '0';
            path.style.width = '100vw';
            path.style.height = '100vh';
            path.style.maxWidth = 'none';
            path.style.maxHeight = 'none';
            path.style.background = '#000';
            if (path !== video) {
                path.style.position = 'fixed';
                path.style.left = '0';
                path.style.top = '0';
            }
            path = parent;
        }
        video.style.display = 'block';
        video.setAttribute('playsinline', '');
        video.setAttribute('webkit-playsinline', '');
        function removeWebsiteControls() {
            if (video.controls) video.controls = false;
            if (video.hasAttribute('controls')) video.removeAttribute('controls');
            if (video.hasAttribute('poster')) video.removeAttribute('poster');
        }
        removeWebsiteControls();
        player.observer = new MutationObserver(removeWebsiteControls);
        player.observer.observe(video, {attributes: true, attributeFilter: ['controls', 'poster']});
        // A frame queued before an in-page switch still belongs to the previous channel.
        video.addEventListener('emptied', function() {
            player.switching = false;
            player.frameReady = false;
            player.frameRequested = false;
            player.playRequested = false;
            player.blocked = false;
            player.epoch++;
        });
        video.addEventListener('loadstart', function() { player.switching = false; });
        video.addEventListener('playing', function() { player.playRequested = false; });
        player.select = select;
        player.shift = shift;
        // Keep initialized CCTV controls available when a slot is unavailable. A late
        // media event must not start audio behind a closed or blocked programme.
        function hold(event) {
            if (event.target && event.target.tagName === 'VIDEO') event.target.pause();
        }
        player.park = function(held) {
            if (!!player.held === held) return;
            player.held = held;
            if (held) {
                document.addEventListener('play', hold, true);
                video.pause();
            } else {
                document.removeEventListener('play', hold, true);
            }
        };
        player.toggle = function(paused) {
            // A delayed play from a quality switch or recovery must respect the remote.
            player.paused = paused;
            player.park(paused);
            if (!paused) {
                player.playRequested = false;
                player.blocked = false;
                requestPlay();
            }
        };
        player.read = function() {
            var active = document.querySelector(national ? '#player video' : 'video');
            if (!active || active !== video) return null;
            // Read the notice before status() can request playback. Avoid reading
            // layout on the steady path while decoded frames are advancing.
            var denied = false;
            if (national && (player.switching || !player.frameReady || video.paused ||
                    video.error || video.readyState < 2 || !video.currentTime || !video.videoWidth)) {
                var notice = restricted();
                if (!notice) player.ignorePreviousNotice = false;
                else denied = !player.ignorePreviousNotice;
            }
            if (denied) player.park(true);
            var state = denied ? 'restricted' : status(false);
            var report = {state: state, time: Math.round(video.currentTime * 1000),
                width: video.videoWidth, height: video.videoHeight};
            if (national) {
                if (state === 'pending' && player.ignorePreviousNotice) report.previousNotice = true;
                report.channel = String(window.playerParas && window.playerParas.t || '').slice(0, 16);
                report.choices = options();
                report.selected = textOf('player_resolution_show').slice(0,12);
                report.clock = textOf('timeshift_text_time').slice(0,8);
                report.date = textOf('timeshift_text_date').slice(0,12);
                var live = byId('return_to_live');
                report.shift = !!live && live.style.display === 'block';
            }
            return report;
        };
        video.defaultMuted = false;
        if (!national) {
            video.muted = false;
            video.volume = 1;
        }
    }

    function requestPlay() {
        if (player.held || player.paused || player.playRequested || !video.paused) return;
        // Let CCTV create and initialise its player before requesting playback.
        if (national && !video.readyState && !video.currentSrc) return;
        player.playRequested = true;
        var epoch = player.epoch;
        try {
            var promise = video.play();
            if (promise && promise.catch) promise.catch(function(error) {
                if (player.epoch !== epoch) return;
                if (error && error.name === 'NotAllowedError') player.blocked = true;
                else player.playRequested = false;
            });
        } catch (error) {
            player.blocked = true;
        }
    }

    function status(force) {
        if (force) {
            player.playRequested = false;
            player.blocked = false;
            player.paused = false;
            video.muted = false;
        }
        if (player.switching) return 'pending';
        if (video.error) return 'error';
        if (player.blocked) return 'blocked';
        if (player.paused) return 'paused';
        if (!player.frameReady && !player.frameRequested) {
            var epoch = player.epoch;
            if (typeof video.requestVideoFrameCallback === 'function') {
                player.frameRequested = true;
                video.requestVideoFrameCallback(function() {
                    if (player.epoch === epoch) player.frameReady = true;
                });
            } else if (video.readyState >= 2 && video.videoWidth > 0 && !video.paused) {
                player.frameRequested = true;
                requestAnimationFrame(function() {
                    requestAnimationFrame(function() {
                        if (player.epoch !== epoch) return;
                        player.frameReady = video.readyState >= 2 && !video.paused;
                        player.frameRequested = false;
                    });
                });
            }
        }
        requestPlay();
        if (!player.frameReady || video.paused || video.readyState < 2 || !video.videoWidth) return 'pending';
        // The desktop player may restore a silent preference after its controls initialise.
        // The remote controls system volume. Keep a nonzero website volume intact.
        if (national && !player.held) {
            if (video.volume === 0) video.volume = 0.5;
            if (video.muted) video.muted = false;
        }
        return 'playing';
    }
    return expectedPage ? player.read() : status(forcePlay);
})
