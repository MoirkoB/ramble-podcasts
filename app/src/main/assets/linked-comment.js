(videoId, commentId, choose = false, preferredAuthor = '') => {
  const renderers = 'ytd-comment-view-model, ytd-comment-renderer, ytm-comment-renderer, ytm-comment-view-model';
  const content = '#content-text, #comment-content, .YtmCommentRendererText, .comment-text, .comment-text-content, .yt-core-attributed-string[role="text"]';
  const profileSelector = '#author-text, a.YtmCommentRendererIconContainer, a.comment-author-name';
  const youtube = url => url.protocol === 'https:' && /^(www\.|m\.)?youtube\.com$/i.test(url.hostname);
  const watch = new URL(location.href);
  const sameVideo = url => youtube(url) && url.pathname === '/watch' && url.searchParams.get('v') === videoId;
  if (!sameVideo(watch)) return choose ? {choices:[]} : null;
  const sameTarget = url => !!commentId && sameVideo(url) && url.searchParams.get('lc') === commentId;

  const profileOf = comment => comment.querySelector(profileSelector);
  const verifiedHandle = profile => {
    const href = profile?.getAttribute('href');
    if (!href) return '';
    const url = new URL(href, watch);
    return youtube(url) && /^\/@[a-z0-9._-]+\/?$/i.test(url.pathname)
      ? url.pathname.slice(1).replace(/\/$/, '') : '';
  };
  const authorOf = comment => {
    const profile = profileOf(comment);
    const handle = verifiedHandle(profile);
    if (handle) return handle;
    const label = profile && (profile.innerText.trim() || profile.getAttribute('aria-label'));
    return (label || '').trim().slice(0, 100);
  };
  const preferred = /^@[a-z0-9._-]{1,100}$/i.test(preferredAuthor);
  const preferredHandle = preferredAuthor.toLowerCase();
  const matchesAuthor = comment => verifiedHandle(profileOf(comment)).toLowerCase() === preferredHandle;
  const timestampLine = /^[^\S\r\n]*(?:[>↳•*–-][^\S\r\n]*)?(?:\[\d{1,5}(?::\d\d){1,2}\]|\(\d{1,5}(?::\d\d){1,2}\)|\d{1,5}(?::\d\d){1,2})[^\S\r\n]+\S/gm;
  const count = text => (text.match(timestampLine) || []).length;

  let match = null;
  let body = null;
  const useExact = (marker, comment) => {
    if (!comment || (preferred && !matchesAuthor(comment))) return false;
    const part = comment.querySelector(content);
    if (!part || part.contains(marker)) return false;
    match = comment;
    body = part;
    return true;
  };

  if (!choose || preferred) {
    for (const link of document.querySelectorAll('a[href*="lc="]')) {
      if (sameTarget(new URL(link.href, watch)) && useExact(link, link.closest(renderers))) break;
    }
    if (!match && sameTarget(watch)) {
      for (const badge of document.querySelectorAll(
          '[aria-label="Highlighted comment"], ytm-comment-badge-renderer, #highlighted-comment')) {
        const label = badge.getAttribute('aria-label') || badge.innerText.trim();
        if (label === 'Highlighted comment' && useExact(badge, badge.closest(renderers))) break;
      }
    }
  }

  if (preferred && !match) {
    const candidates = new Map();
    for (const comment of document.querySelectorAll(renderers)) {
      if (!matchesAuthor(comment)) continue;
      const text = comment.querySelector(content);
      if (!text || !text.getClientRects().length || count(text.innerText) < 3) continue;
      candidates.set(text.innerText, {comment, text});
    }
    if (candidates.size !== 1) return {preferred:true, ambiguous:candidates.size > 1};
    const only = candidates.values().next().value;
    match = only.comment;
    body = only.text;
  }

  if (match && body) {
    const expand = match.querySelector('#more:not([hidden]), button[aria-label="Read more"]') ||
      (match.querySelectorAll && Array.from(match.querySelectorAll('button')).find(b => /^read more$/i.test(b.textContent.trim())));
    if (expand && expand.getClientRects().length && expand.getAttribute('aria-expanded') !== 'true') {
      expand.click();
      return preferred ? {preferred:true, expanding:true} : null;
    }
    const text = body.innerText;
    if (!text.trim() || (preferred && count(text) < 3)) return preferred ? {preferred:true} : null;
    if (text.length > 48000) return {preferred, tooLong:true};
    return {preferred, text, author:authorOf(match)};
  }

  if (!choose) return null;
  const options = [];
  let tooLong = false;
  const seen = new Set();
  for (const comment of document.querySelectorAll(renderers)) {
    if (!comment.getClientRects().length) continue;
    const part = comment.querySelector(content);
    if (!part || !part.getClientRects().length) continue;
    const text = part.innerText;
    // A one-off link in ordinary conversation isn't a chapter list.
    if (count(text) < 2 && !/^\s*[[(](?:0:00|00:00|0:00:00|00:00:00)[\])]\s+\S/m.test(text)) continue;
    if (text.length > 48000) { tooLong = true; continue; }
    const author = authorOf(comment);
    const key = author + '\n' + text;
    if (seen.has(key)) continue;
    seen.add(key);
    const rect = part.getBoundingClientRect();
    options.push({text, author, inView:rect.bottom > 0 && rect.top < window.innerHeight});
    if (options.length >= 24) break;
  }
  options.sort((a,b) => Number(b.inView) - Number(a.inView));
  const choices = [];
  let remaining = 120000;
  for (const row of options) {
    if (row.text.length > remaining) continue;
    choices.push(row);
    remaining -= row.text.length;
    if (choices.length === 12) break;
  }
  return {choices, tooLong};
}
