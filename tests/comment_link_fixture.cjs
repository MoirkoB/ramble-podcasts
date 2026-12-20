const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const video = 'O5Hv6InVoG8', id = 'UgzUgbyO_XsPdzMIkZR4AaABAg';
const exact = 'https://www.youtube.com/watch?v=' + video + '&lc=' + id;
const asset = fs.readFileSync('app/src/main/assets/linked-comment.js', 'utf8');
let expanded = false;
function fixture(text, opts = {}) {
    const body = {innerText: text, contains: node => !!node.inside};
    const element = {
        querySelector(selector) {
            if (selector.startsWith('#content-text')) return body;
            if (selector.startsWith('#author-text')) return {innerText: '@fixture', getAttribute: () => null};
            return opts.collapsed && !expanded ? {
                getClientRects: () => [1], getAttribute: () => 'false', click: () => { expanded = true; }
            } : null;
        }
    };
    return {
        href: opts.href || exact, inside: opts.inside, closest: () => element,
        getAttribute: () => 'Highlighted comment'
    };
}

function read(links, badges = [], page = exact) {
    const sandbox = {document: {querySelector: () => null, querySelectorAll: selector => selector.startsWith('a[') ? links : badges},
        URL, location: {href: page}, video, id};
    return vm.runInNewContext('(' + asset + ')(video,id)', sandbox);
}

const match = fixture('[0:00] Intro\n > 1:05 Detail');
const forgedInText = fixture('0:00 Wrong comment', {inside: true});
const other = fixture('0:00 Other comment', {href: exact + 'suffix'});
const wrongVideo = fixture('0:00 Wrong video', {href: exact.replace(video, 'v52tmG5jiOE')});
assert.equal(read([other, forgedInText, wrongVideo, match]).text, match.closest().querySelector('#content-text').innerText);
assert.equal(read([other, forgedInText, wrongVideo]), null);
assert.equal(read([], [match]).author, '@fixture');
assert.equal(read([], [match], exact + 'suffix'), null);
const collapsed = fixture('0:00 Full text', {collapsed: true});
assert.equal(read([collapsed]), null);
assert.equal(expanded, true);
assert.equal(read([collapsed]).text, '0:00 Full text');
assert.equal(read([fixture('x'.repeat(48_001))]).tooLong, true);
console.log('Permalink, spoofed links, highlight, expansion, and length fixtures passed.');

function mobileComment(text, handle, top) {
    const body = {
        innerText: text,
        getClientRects: () => [1],
        getBoundingClientRect: () => ({top, bottom: top + 900})
    };
    return {
        getClientRects: () => [1],
        querySelector(selector) {
            if (selector.includes('.YtmCommentRendererText')) return body;
            if (selector.includes('.YtmCommentRendererIconContainer'))
                return {innerText:'', getAttribute: name => name === 'href' ? '/' + handle : null};
            return null;
        }
    };
}

const mobileURL = exact.replace('www.youtube.com','m.youtube.com');
const competing = mobileComment('[0:00] Competing introduction\n > 1:25 Intro', '@other', 1600);
const requested = mobileComment('Timestamps\n[0:00] Chapters.\n[1:18] Intro.\n   > 6:36 A detail.', '@fixture', 4);
const casual = mobileComment('This happened at 1:18 in the episode.', '@chat', 290);
const oneOff = mobileComment('14:10 Saw that too.', '@oneoff', 220);
const mobileDoc = {querySelector: () => null, querySelectorAll: selector => selector.startsWith('ytd-comment-view-model')
    ? [competing, requested, casual, oneOff] : []};
function readMobile(choose, page = mobileURL) {
    return vm.runInNewContext('(' + asset + ')(video,id,choose)', {
        document: mobileDoc, window:{innerHeight:740}, location:{href:page}, URL, video, id, choose
    });
}
assert.equal(readMobile(false), null, 'Never infer exact identity from mobile order or timestamp text');
const mobileOptions = readMobile(true).choices;
assert.equal(mobileOptions.length, 2);
assert.equal(mobileOptions[0].author, '@fixture', 'Visible opted-in candidate first');
assert.equal(mobileOptions[0].text.split('\n').at(-1), '   > 6:36 A detail.');
assert.equal(mobileOptions[1].author, '@other', 'Nearby timestamp list remains a separate choice');
assert.equal(readMobile(true, mobileURL.replace(video, 'v52tmG5jiOE')).choices.length, 0);
console.log('Mobile text-only timestamp comments are previewed without silently guessing the author.');

const wanChapters = 'Timestamps\n[0:00] Chapters.\n[1:18] Intro.\n   > 6:36 A detail.';
const episodeTitle = 'The Biggest Media Hack In 15 Years - WAN Show December 18, 2026 - YouTube';
const wanAuthor = () => mobileComment(wanChapters, '@NoKi1119', 10);

function readWan({url = mobileURL, owner = '@WANShowYT', title = '', choose = false,
    rows = [competing, wanAuthor()], links = []} = {}) {
    return vm.runInNewContext('(' + asset + ')(video,id,choose)', {
        document: {
            title,
            querySelectorAll: selector => selector.startsWith('ytd-comment-view-model') ? rows
                : selector.startsWith('a[') ? links : [],
            querySelector: selector => owner && selector.startsWith('ytm-slim-video')
                ? {innerText: 'Episode title\n' + owner + '\n20 views'} : null
        }, location:{href:url}, URL, video, id, choose
    });
}
assert.equal(readWan().author, '@NoKi1119');
assert.equal(readWan({choose:true}).text, wanChapters, 'Manual retry also bypasses the chooser');
assert.equal(readWan({owner:null, title:episodeTitle, url:mobileURL.split('&lc=')[0]}).author,
    '@NoKi1119', 'The dated episode title and video ID survive opening the mobile comments panel');
assert.equal(readWan({owner:'@DifferentShow'}), null, 'Never uses the author fallback for another show');
assert.equal(readWan({rows:[wanAuthor(),wanAuthor()]}).text, wanChapters, 'Duplicated DOM rows are not ambiguous');
assert.equal(readWan({rows:[wanAuthor(),mobileComment(wanChapters + '\n9:00 Alternative', '@NoKi1119', 15)]}).ambiguous, true);
const missing = readWan({rows:[competing], choose:true});
assert.equal(missing.wan, true);
assert.equal(missing.text, undefined);
assert.equal(missing.choices, undefined, 'With no NoKi comment there is no fallback picker');
assert.equal(readWan({rows:[competing], links:[match]}).text, undefined, 'Even an exact link to another author is not used on WAN Show');
assert.equal(readWan({url:mobileURL.replace(video, 'v52tmG5jiOE')}), null, 'Never reads another video');
console.log('Verified WAN Show skips the chooser and refuses substitutions, including after mobile drops the comment ID.');
