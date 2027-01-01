(function(forcePlay, expectedPage, quiet, session) {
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
    var player = window.__ztvPlayer;
    var video = document.querySelector(national ? '#player video' : 'video');
    // Some programmes replace the video with the site's notice before any
    // media is created. A notice left over from the previous slot is ambiguous.
    if (!video && expectedPage && restricted()) {
        return player && player.ignorePreviousNotice
            ? {state: 'pending', previousNotice: true} : {state: 'restricted'};
    }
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

    function decoded() {
        try {
            var q = video.getVideoPlaybackQuality && video.getVideoPlaybackQuality();
            if (q) return Math.max(0, q.totalVideoFrames - (q.droppedVideoFrames || 0));
        } catch (ignored) { /* New media may not have statistics yet. */ }
        return video.webkitDecodedFrameCount || 0;
    }

    function resetFrame() {
        player.epoch++;
        player.frameReady = player.frameRequested = player.playRequested = false;
        player.firstCount = decoded();
        player.firstTime = video.currentTime || 0;
    }

    // Keep a single frame inside this same page while its media element is being
    // replaced. No pixels are read back or sent across the WebView boundary.
    function freeze() {
        if (player.still || !video.videoWidth || video.readyState < 2 || !document.body.appendChild) return;
        try {
            var still = document.createElement('canvas');
            still.width = video.videoWidth;
            still.height = video.videoHeight;
            still.style.cssText = 'position:fixed;inset:0;width:100vw;height:100vh;object-fit:contain;'
                + 'z-index:2147483647;background:#000;pointer-events:none';
            still.getContext('2d').drawImage(video, 0, 0);
            document.body.appendChild(still);
            player.still = still;
        } catch (ignored) { /* The native timeline also covers unsupported renderers. */ }
    }

    function releaseStill() {
        if (player.still) player.still.remove();
        player.still = null;
    }

    // A media seek is only safe inside the current continuous, buffered range.
    // Preserve the programme clock as HTMLMediaElement.currentTime is relative.
    function bufferedSeek(seconds) {
        if (!seconds || !Number.isFinite(seconds) || video.readyState < 2 || video.seeking) return false;
        var from = video.currentTime;
        var to = from + seconds;
        var ranges = video.buffered;
        if (!ranges) return false;
        for (var i = 0; i < ranges.length; i++) {
            if (ranges.start(i) > Math.min(from, to) || ranges.end(i) < Math.max(from, to) + 0.2) continue;
            try {
                video.currentTime = to;
                player.localSeek = true;
                player.switching = false;
                resetFrame();
                return true;
            } catch (ignored) { return false; }
        }
        return false;
    }

    // Use CCTV's page player with the same public channel identifiers as its guide.
    // A fresh document remains the fallback if the public controls change.
    function shift(channel, start, jump, seconds, nextSession) {
        var params = window.playerParas;
        if (!national || !params || !/^cctv[a-z0-9]{1,12}$/.test(channel)
                || !Number.isSafeInteger(start) || start < 0) return false;
        var back = byId('return_to_live');
        var returnLive = params.t === channel && !start && back && back.style.display === 'block';
        if (!returnLive && typeof window.createLivePlayer !== 'function') return false;
        try {
            player.ignorePreviousNotice = restricted();
            player.session = nextSession;
            if (jump && !player.ignorePreviousNotice) freeze();
            player.park(false);
            player.paused = player.blocked = false;
            if (jump && params.t === channel && start && back && back.style.display === 'block'
                    && !player.ignorePreviousNotice && bufferedSeek(seconds)) return true;
            player.localSeek = false;
            resetFrame();
            player.switching = true;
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

    if (!player || player.video !== video) {
        var retained = player && player.still;
        var previousNotice = player && player.ignorePreviousNotice;
        if (player && player.observer && player.observer.disconnect) player.observer.disconnect();
        if (player && player.park) player.park(false);
        player = {video: video, still: retained, ignorePreviousNotice: !!previousNotice,
            frameReady: false, frameRequested: false,
            playRequested: false, blocked: false, paused: false, epoch: 0, session: session};
        window.__ztvPlayer = player;
        resetFrame();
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
                    if (parent.children[i] !== path && parent.children[i] !== retained) {
                        parent.children[i].style.display = 'none';
                    }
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
            player.switching = player.localSeek = false;
            resetFrame();
            player.blocked = false;
        });
        video.addEventListener('loadstart', function() {
            if (player.switching || player.frameReady) resetFrame();
            player.switching = player.localSeek = false;
            player.sourceReady = true;
            if (national) requestFrame();
        });
        video.addEventListener('playing', function() { player.playRequested = false; });
        player.select = select;
        player.shift = shift;
        player.reveal = releaseStill;
        player.mute = function(value) {
            player.quiet = value;
            video.muted = value;
        };
        player.resume = function(nextSession) {
            if (restricted() || video.error) return false;
            player.session = nextSession;
            resetFrame();
            player.toggle(false);
            return true;
        };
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
        player.read = function(presented) {
            var active = document.querySelector(national ? '#player video' : 'video');
            if (!active || active !== video) return null;
            // Read the notice before status() can request playback. Avoid reading
            // layout on the steady path while decoded frames are advancing.
            var denied = false;
            if (national && (presented || player.ignorePreviousNotice || player.switching || !player.frameReady || video.paused ||
                    video.error || video.readyState < 2 || !video.currentTime || !video.videoWidth)) {
                var notice = restricted();
                if (!notice) player.ignorePreviousNotice = false;
                else denied = !player.ignorePreviousNotice;
            }
            if (denied) player.park(true);
            var state = denied ? 'restricted' : player.ignorePreviousNotice ? 'pending' : status(false, presented);
            var report = {state: state, time: Math.round(video.currentTime * 1000),
                width: video.videoWidth, height: video.videoHeight};
            if (national) {
                // The provider has initialized its controls and started loading media.
                // A pending channel choice can now replace a speculative load.
                report.canSwitch = !player.switching && !denied && !player.ignorePreviousNotice &&
                    !!(player.sourceReady || video.currentSrc) && typeof window.createLivePlayer === 'function';
                if (player.localSeek) report.localSeek = true;
                if (state === 'playing' && video.buffered) {
                    var ranges = video.buffered, pos = video.currentTime;
                    for (var j = 0; j < ranges.length; ++j) {
                        if (ranges.start(j) <= pos && ranges.end(j) > pos) {
                            report.before = Math.floor((pos - ranges.start(j)) * 1000);
                            report.after = Math.floor((ranges.end(j) - pos) * 1000);
                            break;
                        }
                    }
                }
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
        if (quiet) player.mute(true);
        else if (!national) {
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

    // A blocked main thread can delay the next host poll by a whole segment.
    // Deliver a single, bounded snapshot from the compositor callback instead.
    function presentedFrame(epoch, metadata) {
        if (player.epoch !== epoch || window.__ztvPlayer !== player) return;
        player.frameRequested = false;
        if (player.switching || player.held || player.paused || video.paused || video.error) return;
        var confirmed = metadata && metadata.width > 0 && metadata.height > 0 &&
            Math.abs(metadata.mediaTime - video.currentTime) < 0.55;
        if (video.seeking && (!confirmed || player.localSeek)) return;
        player.frameReady = true;
        if (!national || !player.session || !window.VeluneFrame || player.sent === player.session) return;
        var report = player.read(!!confirmed);
        if (!report || report.state !== 'playing' || player.ignorePreviousNotice) return;
        player.sent = player.session;
        try {
            window.VeluneFrame.postMessage(player.session + ':' + JSON.stringify(report));
        } catch (ignored) { /* Polling is always available. */ }
    }

    function requestFrame() {
        if (!player.frameReady && !player.frameRequested && (!video.seeking || (national && !player.localSeek))) {
            var epoch = player.epoch;
            if (typeof video.requestVideoFrameCallback === 'function') {
                player.frameRequested = true;
                try {
                    video.requestVideoFrameCallback(function(now, metadata) {
                        presentedFrame(epoch, metadata);
                    });
                } catch (ignored) { player.frameRequested = false; }
            } else if (!video.seeking && video.readyState >= 2 && video.videoWidth > 0 && !video.paused) {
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
    }

    function status(force, presented) {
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
        requestFrame();
        requestPlay();
        if (video.paused || (!presented && (video.seeking || video.readyState < 2))
                || !video.videoWidth || !video.videoHeight) {
            return 'pending';
        }
        // Some TV WebViews starve requestVideoFrameCallback during a long site task.
        // Audio time or canplay alone is not proof of a decoded video frame.
        if (!player.frameReady && video.currentTime > player.firstTime + 0.04
                && decoded() >= player.firstCount + 2) player.frameReady = true;
        if (!player.frameReady) return 'pending';
        // The desktop player may restore a silent preference after its controls initialise.
        // The remote controls system volume. Keep a nonzero website volume intact.
        if (player.quiet) {
            if (!video.muted) video.muted = true;
        } else if (national && !player.held) {
            if (video.volume === 0) video.volume = 0.5;
            if (video.muted) video.muted = false;
        }
        return 'playing';
    }
    return expectedPage ? player.read() : status(forcePlay);
})
