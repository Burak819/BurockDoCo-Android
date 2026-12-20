"""Starts yt-dlp with its cache of prepared YouTube players switched on.

Preparing a player is the slow part of a YouTube request. yt-dlp can keep the result but has that switched off,
because it never deletes old players; the app does (PlayerCache.kt). If a yt-dlp update changes these internals,
yt-dlp still runs, only without the cache.

The app reads what happened from the file named in DOCO_PLAYER_CACHE, one line each:
"on", "off <reason>", "loaded <file>", "stored <file>".

With DOCO_COOKIES=stdin the session cookies come in through stdin and stay in memory: yt-dlp itself would need a file.
"""
import contextlib
import io
import json
import os
import sys
import tempfile
import types

import yt_dlp

FLAG = '_ENABLE_PREPROCESSED_PLAYER_CACHE'


def report(text):
    with contextlib.suppress(OSError, KeyError), open(os.environ['DOCO_PLAYER_CACHE'], 'a', encoding='utf-8') as file:
        file.write(text + '\n')


def round_trip(provider, requests, watched):
    """Solves the same request twice with a pretend engine; True if the second one used the stored player."""
    seen = []

    def engine(stdin):
        seen.append(stdin)
        answer = {'type': 'result', 'responses': [{'type': 'result', 'data': {'a': 'b'}}]}
        if stdin.startswith('original'):
            answer['preprocessed_player'] = 'prepared'
        return json.dumps(answer)

    def ignore(*args, **kwargs):
        pass

    with tempfile.TemporaryDirectory() as folder:
        downloader = types.SimpleNamespace(
            params={'cachedir': folder}, write_debug=ignore, report_warning=ignore, to_screen=ignore)
        ie = types.SimpleNamespace(
            cache=yt_dlp.cache.Cache(downloader), _downloader=downloader,
            get_param=lambda key, default=None, *args, **kwargs: default,
            _load_player=lambda *args, **kwargs: 'original')
        logger = types.SimpleNamespace(**dict.fromkeys(('trace', 'debug', 'info', 'warning', 'error'), ignore))
        for _ in range(2):
            solver = provider(ie, logger, {})
            solver._run_js_runtime = engine
            solver._construct_stdin = lambda player, cached, requests: f'{player} {cached}'
            answers = [answer.response.output.results for answer in solver._real_bulk_solve(requests)]
            if answers != [{'a': 'b'}]:
                return False
    return seen == ['original False', 'prepared True'] and [line.split()[0] for line in watched] == ['stored', 'loaded']


def switch_on():
    from yt_dlp.extractor.youtube.jsc._builtin.ejs import EJSBaseJCP
    from yt_dlp.extractor.youtube.jsc._builtin.quickjs import QuickJSJCP
    from yt_dlp.extractor.youtube.jsc.provider import JsChallengeRequest, JsChallengeType, NChallengeInput

    before = getattr(EJSBaseJCP, FLAG)
    setattr(EJSBaseJCP, FLAG, True)
    watched = []
    tell = [watched.append]
    watch('load', 'loaded', tell)
    watch('store', 'stored', tell)
    try:
        request = JsChallengeRequest(JsChallengeType.N, NChallengeInput('https://example.com/base.js', ['a']))
        if not round_trip(QuickJSJCP, [request], watched):
            raise RuntimeError('the stored player was not used')
    except BaseException:
        setattr(EJSBaseJCP, FLAG, before)
        raise
    finally:
        tell[0] = report


def watch(name, word, tell):
    """Reports every file that yt-dlp's cache reads or writes, so that the app can delete a bad one."""
    original = getattr(yt_dlp.cache.Cache, name)

    def wrapper(self, section, key, *args, **kwargs):
        result = original(self, section, key, *args, **kwargs)
        if self.enabled and (name == 'store' or result):
            with contextlib.suppress(Exception):
                path = self._get_cache_fn(section, key, 'json')
                os.utime(path)  # the app keeps the most recently used players
                tell[0](f'{word} {path}')
        return result

    setattr(yt_dlp.cache.Cache, name, wrapper)


def take_cookies():
    jar = io.StringIO(sys.stdin.read())
    parse = yt_dlp.parse_options

    def with_cookies(*args, **kwargs):
        parsed = parse(*args, **kwargs)
        parsed.ydl_opts['cookiefile'] = jar
        return parsed

    yt_dlp.parse_options = with_cookies


try:
    switch_on()
    report('on')
except Exception as error:
    report(f'off {type(error).__name__}: {error}')

if __name__ == '__main__':
    if os.environ.get('DOCO_COOKIES') == 'stdin':
        take_cookies()
    yt_dlp.main()
