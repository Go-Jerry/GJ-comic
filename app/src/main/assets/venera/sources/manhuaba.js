/**
 * 漫吧（manhuaba.com）
 *
 * siteUrl: https://www.manhuaba.com   （供外层补 Referer / 同站判定使用）
 *
 * 取图链路：
 * 章节页 HTML 内没有静态图片地址，图片列表由前端脚本加密后写入
 *   <script>var params='<base64>'</script>
 * 解码方式：base64 -> [16 字节 IV][AES-128-CBC 密文]，明文为 JSON，images 字段为图片地址数组。
 * 图片地址统一走 s2.325784.xyz 代理，代理 URL 尾部内嵌 base64 的真实 CDN 地址。
 * 本脚本用纯 JS 复现该 AES-128-CBC 解密，无需浏览器运行时（pic-v2.js 只是浏览器端加载器）。
 *
 * 章节版本说明：
 * 站点同一话常同时保留旧库与迁移后新库两条记录。新库图片路径形如
 * /kk/<slug>/<n>/xxx.webp（实测抽样全部可访问）；旧库路径已被部分清理（实测约四成 404）。
 * 因此本脚本：1) 详情页按话号归并，优先使用后出现的新库章节；
 * 2) 章节图为旧路径时先 HEAD 探测，失败则回退到同话其它章节记录；全部失效则明确报错。
 */
const MB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0";
const MB_KEY = "9S8$vJnU2ANeSRoF";

// ---------- AES 基础表 ----------
const MB_SBOX = new Uint8Array(256);
const MB_INV_SBOX = new Uint8Array(256);
(function () {
    function xtime(x) { return ((x << 1) ^ ((x & 0x80) ? 0x1b : 0)) & 0xff; }
    function mul(a, b) { var r = 0; while (b) { if (b & 1) r ^= a; a = xtime(a); b >>= 1; } return r & 0xff; }
    var inv = new Uint8Array(256);
    for (var a = 1; a < 256; a++) {
        for (var b = 1; b < 256; b++) { if (mul(a, b) === 1) { inv[a] = b; break; } }
    }
    for (var i = 0; i < 256; i++) {
        var x = i === 0 ? 0 : inv[i];
        var s = x
            ^ (((x << 1) | (x >>> 7)) & 0xff)
            ^ (((x << 2) | (x >>> 6)) & 0xff)
            ^ (((x << 3) | (x >>> 5)) & 0xff)
            ^ (((x << 4) | (x >>> 4)) & 0xff)
            ^ 0x63;
        MB_SBOX[i] = s;
        MB_INV_SBOX[s] = i;
    }
})();

function mbMul(a, b) {
    var r = 0;
    for (var i = 0; i < 8; i++) {
        if (b & 1) r ^= a;
        var hi = a & 0x80;
        a = (a << 1) & 0xff;
        if (hi) a ^= 0x1b;
        b >>= 1;
    }
    return r;
}

function mbExpandKey(key) {
    var nk = key.length / 4;
    var nr = nk + 6;
    var w = new Uint8Array(16 * (nr + 1));
    w.set(key, 0);
    var rcon = 1;
    for (var i = nk; i < 4 * (nr + 1); i++) {
        var t = [w[(i - 1) * 4], w[(i - 1) * 4 + 1], w[(i - 1) * 4 + 2], w[(i - 1) * 4 + 3]];
        if (i % nk === 0) {
            var tmp = t[0];
            t[0] = MB_SBOX[t[1]] ^ rcon; t[1] = MB_SBOX[t[2]]; t[2] = MB_SBOX[t[3]]; t[3] = MB_SBOX[tmp];
            rcon = mbMul(rcon, 2);
        } else if (nk > 6 && i % nk === 4) {
            t = [MB_SBOX[t[0]], MB_SBOX[t[1]], MB_SBOX[t[2]], MB_SBOX[t[3]]];
        }
        for (var j = 0; j < 4; j++) w[i * 4 + j] = w[(i - nk) * 4 + j] ^ t[j];
    }
    return { w: w, nr: nr };
}

function mbDecryptBlock(input, w, nr) {
    var s = new Uint8Array(input);
    var i, c;
    for (i = 0; i < 16; i++) s[i] ^= w[(nr * 16) + i];
    for (var round = nr - 1; round >= 0; round--) {
        var t = new Uint8Array(16);
        for (c = 0; c < 4; c++) {
            for (var r = 0; r < 4; r++) t[(((c + r) % 4) * 4) + r] = s[(c * 4) + r];
        }
        s = t;
        for (i = 0; i < 16; i++) s[i] = MB_INV_SBOX[s[i]];
        for (i = 0; i < 16; i++) s[i] ^= w[(round * 16) + i];
        if (round > 0) {
            for (c = 0; c < 4; c++) {
                var a0 = s[c * 4], a1 = s[c * 4 + 1], a2 = s[c * 4 + 2], a3 = s[c * 4 + 3];
                s[c * 4] = mbMul(a0, 14) ^ mbMul(a1, 11) ^ mbMul(a2, 13) ^ mbMul(a3, 9);
                s[c * 4 + 1] = mbMul(a0, 9) ^ mbMul(a1, 14) ^ mbMul(a2, 11) ^ mbMul(a3, 13);
                s[c * 4 + 2] = mbMul(a0, 13) ^ mbMul(a1, 9) ^ mbMul(a2, 14) ^ mbMul(a3, 11);
                s[c * 4 + 3] = mbMul(a0, 11) ^ mbMul(a1, 13) ^ mbMul(a2, 9) ^ mbMul(a3, 14);
            }
        }
    }
    return s;
}

// ---------- 编解码工具 ----------
function mbB64ToBytes(str) {
    const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    const clean = String(str).replace(/[^A-Za-z0-9+/]/g, "");
    const out = [];
    let buf = 0, bits = 0;
    for (let i = 0; i < clean.length; i++) {
        const v = chars.indexOf(clean.charAt(i));
        if (v < 0) continue;
        buf = ((buf << 6) | v) & 0xffffff;
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            out.push((buf >> bits) & 0xff);
        }
    }
    return new Uint8Array(out);
}

function mbUtf8Decode(bytes) {
    let out = "", i = 0;
    while (i < bytes.length) {
        const b = bytes[i];
        let cp = 0, n = 0;
        if (b < 0x80) { cp = b; n = 1; }
        else if ((b & 0xe0) === 0xc0) { cp = b & 0x1f; n = 2; }
        else if ((b & 0xf0) === 0xe0) { cp = b & 0x0f; n = 3; }
        else if ((b & 0xf8) === 0xf0) { cp = b & 0x07; n = 4; }
        else { i++; continue; }
        if (i + n > bytes.length) break;
        for (let j = 1; j < n; j++) cp = (cp << 6) | (bytes[i + j] & 0x3f);
        i += n;
        if (cp > 0xffff) {
            cp -= 0x10000;
            out += String.fromCharCode(0xd800 + (cp >> 10), 0xdc00 + (cp & 0x3ff));
        } else {
            out += String.fromCharCode(cp);
        }
    }
    return out;
}

function mbStrToBytes(str) {
    const out = new Uint8Array(str.length);
    for (let i = 0; i < str.length; i++) out[i] = str.charCodeAt(i) & 0xff;
    return out;
}

function mbAesCbcDecrypt(key, data) {
    if (data.length <= 16) throw "章节数据长度异常";
    const ks = mbExpandKey(key);
    const iv = data.subarray(0, 16);
    const body = data.subarray(16);
    const out = new Uint8Array(body.length);
    let prev = iv;
    for (let off = 0; off < body.length; off += 16) {
        const block = body.subarray(off, off + 16);
        const dec = mbDecryptBlock(block, ks.w, ks.nr);
        for (let i = 0; i < 16; i++) out[off + i] = dec[i] ^ prev[i];
        prev = block;
    }
    let end = out.length;
    const pad = out[end - 1];
    if (pad > 0 && pad <= 16 && end - pad >= 0) end -= pad;
    return out.subarray(0, end);
}

function mbStripTags(s) {
    return String(s || "").replace(/<[^>]*>/g, "").replace(/\s+/g, " ").trim();
}

// 从章节页 HTML 提取并解密图片列表
function mbChapterImages(html) {
    const cands = [];
    const re = /params\s*=\s*'([^']*)'/g;
    let m;
    while ((m = re.exec(html))) cands.push(m[1]);
    let payload = "";
    for (const c of cands) if (c.length > payload.length) payload = c;
    if (!payload) return [];
    const raw = mbB64ToBytes(payload);
    const plain = mbAesCbcDecrypt(mbStrToBytes(MB_KEY), raw);
    const text = mbUtf8Decode(plain);
    let json;
    try {
        json = JSON.parse(text);
    } catch (e) {
        throw "章节数据解密失败";
    }
    const list = json["images"] || [];
    const images = [];
    for (const u of list) if (u) images.push(String(u));
    return images;
}

// 还原代理地址中内嵌的真实 CDN 地址
// 代理形如 https://s2.325784.xyz/api/v1/proxy?u=<base64>，也兼容路径尾部直接内嵌 base64
function mbRealUrl(url) {
    const s = String(url || "");
    let cand = "";
    const q = /[?&](?:u|url|src|path)=([^&#]+)/i.exec(s);
    if (q) cand = q[1];
    if (!cand) {
        const m = /^https?:\/\/[^\/]+\/(.+)$/.exec(s);
        if (!m) return "";
        const segs = m[1].split("/");
        cand = segs[segs.length - 1] || "";
    }
    try { cand = decodeURIComponent(cand); } catch (e) { }
    // 少数节点直接给真实地址（未做 base64），原样返回
    if (/^https?:\/\//i.test(cand)) return cand;
    cand = cand.replace(/ /g, "+").replace(/-/g, "+").replace(/_/g, "/");
    const bytes = mbB64ToBytes(cand);
    if (!bytes.length) return "";
    return mbUtf8Decode(bytes);
}

// 解析列表卡片：<a href="/comic/xxx" title="..." ...><img data-original="...">
function mbParseCards(html) {
    const result = [];
    const seen = {};
    const segs = String(html).split('<a href="/comic/');
    for (let i = 1; i < segs.length; i++) {
        const seg = segs[i];
        const q = seg.indexOf('"');
        if (q <= 0) continue;
        const slug = seg.substring(0, q);
        if (!/^[A-Za-z0-9]+$/.test(slug)) continue;
        const head = seg.substring(0, q + 400);
        const tm = /title="([^"]*)"/.exec(head);
        const cm = /data-original="([^"]+)"/.exec(seg.substring(0, 1600));
        if (!tm || !cm) continue;
        if (seen[slug]) continue;
        seen[slug] = 1;
        result.push(new Comic({
            id: "/comic/" + slug,
            title: tm[1],
            cover: cm[1]
        }));
    }
    return result;
}

/** @type {import('./_venera_.js')} */
class Manhuaba extends ComicSource {
    name = "漫吧";

    key = "manhuaba";

    version = "1.0.0";

    minAppVersion = "1.4.0";

    url = "";

    settings = {
        domains: {
            title: "域名",
            type: "input",
            default: "www.manhuaba.com"
        }
    }

    get baseUrl() {
        return `https://${this.loadSetting("domains")}`;
    }

    get headers() {
        return {
            "User-Agent": MB_UA,
            "Referer": this.baseUrl + "/",
            "Accept-Language": "zh-CN,zh;q=0.9"
        };
    }

    // 解析列表页中的漫画卡片（首页分区 / 分类页 / 搜索页通用）
    parseCards(scope) {
        const result = [];
        const seen = {};
        for (const item of scope.querySelectorAll(".module-poster-item")) {
            const href = (item.attributes && item.attributes["href"]) || "";
            const m = /^\/comic\/([A-Za-z0-9]+)/.exec(href);
            if (!m) continue;
            const slug = m[1];
            if (seen[slug]) continue;
            let title = (item.attributes && item.attributes["title"]) || "";
            if (!title) {
                const tEl = item.querySelector(".module-poster-item-title");
                title = tEl ? (tEl.text || "").trim() : "";
            }
            if (!title) continue;
            let cover = "";
            const img = item.querySelector("img");
            if (img && img.attributes) {
                cover = img.attributes["data-original"] || img.attributes["src"] || "";
            }
            seen[slug] = 1;
            result.push(new Comic({
                id: "/comic/" + slug,
                title: title.trim(),
                cover: cover
            }));
        }
        return result;
    }

    // 从分页控件解析最大页
    parseMaxPage(doc) {
        let maxPage = 1;
        try {
            for (const a of doc.querySelectorAll(".paediy a")) {
                const n = parseInt((a.text || "").trim());
                if (!isNaN(n) && n > maxPage) maxPage = n;
            }
        } catch (e) {
            maxPage = 1;
        }
        return maxPage;
    }

    explore = [
        {
            title: this.name,
            type: "multiPartPage",
            load: async () => {
                const res = await Network.get(this.baseUrl + "/", this.headers);
                if (res.status !== 200) {
                    throw `Invalid status code: ${res.status}`;
                }
                const doc = new HtmlDocument(res.body);
                const result = [];
                for (const mod of doc.querySelectorAll(".module")) {
                    const titleEl = mod.querySelector(".module-title");
                    if (!titleEl) continue;
                    let title = (titleEl.text || "").replace(/\s+/g, "");
                    title = title.replace(/MANGALIST$/, "").replace(/RANKING$/, "");
                    if (!title) continue;
                    const comics = this.parseCards(mod);
                    if (!comics.length) continue;
                    let viewMore = null;
                    const moreEl = mod.querySelector(".module-heading-more");
                    const moreHref = moreEl && moreEl.attributes ? moreEl.attributes["href"] : null;
                    if (moreHref && moreHref.indexOf("/comic/") !== 0) {
                        viewMore = {
                            page: "category",
                            attributes: {
                                category: title,
                                param: moreHref
                            }
                        };
                    }
                    result.push({ title: title, comics: comics, viewMore: viewMore });
                }
                if (!result.length) {
                    throw "未解析到首页内容";
                }
                return result;
            }
        }
    ]

    category = {
        title: this.name,
        parts: [
            {
                name: "分类",
                type: "fixed",
                categories: ["国产漫画", "日本漫画", "韩国漫画", "欧美漫画"],
                itemType: "category",
                categoryParams: ["/category/list/1", "/category/list/2", "/category/list/3", "/category/list/4"]
            },
            {
                name: "热榜",
                type: "fixed",
                categories: ["漫画热榜"],
                itemType: "category",
                categoryParams: ["/custom/top"]
            }
        ],
        enableRankingPage: false
    }

    categoryComics = {
        load: async (category, param, options, page) => {
            const url = page > 1 ? `${this.baseUrl}${param}/page/${page}` : `${this.baseUrl}${param}`;
            const res = await Network.get(url, this.headers);
            if (res.status !== 200) {
                throw `Invalid status code: ${res.status}`;
            }
            const doc = new HtmlDocument(res.body);
            return {
                comics: this.parseCards(doc),
                maxPage: this.parseMaxPage(doc)
            };
        }
    }

    search = {
        load: async (keyword, options, page) => {
            const url = `${this.baseUrl}/search?key=${encodeURIComponent(keyword)}` + (page > 1 ? `&page=${page}` : "");
            const res = await Network.get(url, this.headers);
            if (res.status !== 200) {
                throw `Invalid status code: ${res.status}`;
            }
            const doc = new HtmlDocument(res.body);
            return {
                comics: this.parseCards(doc),
                maxPage: this.parseMaxPage(doc)
            };
        },
        enableTagsSuggestions: false
    }

    comic = {
        onThumbnailLoad: (url) => {
            return {
                url: url,
                headers: { "referer": this.baseUrl + "/" }
            };
        },
        onImageLoad: (url) => {
            return {
                url: url,
                headers: { "referer": this.baseUrl + "/" }
            };
        },
        loadInfo: async (id) => {
            const res = await Network.get(this.baseUrl + id, this.headers);
            if (res.status !== 200) {
                throw `Invalid status code: ${res.status}`;
            }
            const doc = new HtmlDocument(res.body);

            let title = "";
            const h1 = doc.querySelector(".module-info-heading h1") || doc.querySelector("h1");
            if (h1) title = (h1.text || "").trim();
            if (!title) throw "无法解析漫画标题";

            let cover = "";
            const poster = doc.querySelector(".module-info-poster img");
            if (poster && poster.attributes) {
                cover = poster.attributes["data-original"] || poster.attributes["src"] || "";
            }

            const descEl = doc.querySelector(".module-info-introduction-content");
            const description = descEl ? (descEl.text || "").trim() : "";

            const tags = { "作者": [], "类型": [], "标签": [] };
            for (const item of doc.querySelectorAll(".module-info-item")) {
                const itemTitleEl = item.querySelector(".module-info-item-title");
                if (!itemTitleEl) continue;
                const itemTitle = (itemTitleEl.text || "").replace(/[：:\s]/g, "");
                const contentEl = item.querySelector(".module-info-item-content");
                if (!contentEl) continue;
                const contentText = (contentEl.text || "").trim();
                if (itemTitle === "作者" && contentText) {
                    for (const a of contentText.split(/[，,、\/]/)) {
                        const v = a.trim();
                        if (v && tags["作者"].indexOf(v) < 0) tags["作者"].push(v);
                    }
                } else if (itemTitle === "更新" || itemTitle === "连载" || itemTitle === "评分") {
                    if (contentText) tags[itemTitle] = [contentText];
                }
            }
            for (const a of doc.querySelectorAll("a")) {
                const href = a.attributes ? a.attributes["href"] : null;
                if (!href || href.indexOf("/category/tags/") !== 0) continue;
                const t = (a.text || "").trim();
                if (t && tags["类型"].indexOf(t) < 0) tags["类型"].push(t);
            }

            // 章节：详情页同一话常同时存在新库与旧库两条记录，按出现顺序相邻同名归并为一话
            const entries = [];
            const seenSlug = {};
            for (const a of doc.querySelectorAll("a")) {
                const href = a.attributes ? a.attributes["href"] : null;
                if (!href) continue;
                const m = /^\/chapter\/([A-Za-z0-9]+)\.html/.exec(href);
                if (!m) continue;
                const slug = m[1];
                if (seenSlug[slug]) continue;
                let name = (a.attributes["title"] || "").trim();
                const text = (a.text || "").replace(/\s+/g, " ").trim();
                if (text && text !== "立即阅读") name = name && name.length < text.length ? text : name;
                if (!name || name === "立即阅读" || name === title) continue;
                seenSlug[slug] = 1;
                entries.push({ slug: slug, title: name });
            }

            // 同一话的多条记录（新库/旧库）合并为一条：key 用 "|" 拼全部 slug，由 loadEp 依次尝试
            const grouped = [];
            for (const e of entries) {
                const last = grouped.length ? grouped[grouped.length - 1] : null;
                if (last && last.title === e.title) last.slugs.push(e.slug);
                else grouped.push({ title: e.title, slugs: [e.slug] });
            }
            const chapters = {};
            for (const g of grouped) chapters[g.slugs.join("|")] = g.title;
            if (!Object.keys(chapters).length) {
                throw "未解析到章节列表";
            }

            return new ComicDetails({
                title: title,
                cover: cover,
                description: description,
                tags: tags,
                chapters: chapters
            });
        },

        loadEp: async (comicId, epId) => {
            const slugs = String(epId || "").split("|").filter((s) => s.length > 0);
            if (!slugs.length) throw "无效的章节ID";

            let fallback = null;
            let lastError = "";
            for (const slug of slugs) {
                try {
                    const res = await Network.get(`${this.baseUrl}/chapter/${slug}.html`, this.headers);
                    if (res.status !== 200) {
                        lastError = `Invalid status code: ${res.status}`;
                        continue;
                    }
                    const images = mbChapterImages(res.body);
                    if (!images.length) {
                        lastError = "章节图片列表为空";
                        continue;
                    }
                    // 新库（/kk/、/hp/）实测可访问，旧库（/scomic/ 等）多数已被清理
                    const real = mbRealUrl(images[0]);
                    if (real.indexOf("/kk/") >= 0 || real.indexOf("/hp/") >= 0) {
                        return { images: images };
                    }
                    if (!fallback) fallback = { images: images };
                } catch (e) {
                    lastError = String(e);
                    continue;
                }
            }
            if (fallback) return fallback;
            throw lastError || "章节图片解析失败";
        },

        enableTagsTranslate: false
    }
}
