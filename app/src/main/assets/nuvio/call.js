(async function() {
    try {
        var getStreams = module.exports.getStreams || globalThis.getStreams;
        if (!getStreams) {
            console.error("getStreams function not found on module.exports or globalThis");
            __capture_result(JSON.stringify([]));
            return;
        }
        var args = JSON.parse(__get_call_args());
        console.log("Calling getStreams with tmdbId=" + args.tmdbId + " type=" + args.mediaType + " s=" + args.season + " e=" + args.episode);
        var result = await getStreams(args.tmdbId, args.mediaType, args.season, args.episode);
        console.log("getStreams returned: " + (result ? result.length : 0) + " streams");
        __capture_result(JSON.stringify(result || []));
    } catch (e) {
        console.error("getStreams error:", e.message || e, e.stack || "");
        __capture_result(JSON.stringify([]));
    }
})();
