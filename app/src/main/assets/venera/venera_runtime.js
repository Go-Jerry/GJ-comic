
/* ==== GJ comic 运行时前置：宿主桥、定时器、sendMessage ==== */
var __nativeTimeout = window.setTimeout.bind(window);
var __nativeSetInterval = window.setInterval.bind(window);

function __b64ToBuf(b64) {
    var bin = atob(b64), len = bin.length, bytes = new Uint8Array(len);
    for (var i = 0; i < len; i++) bytes[i] = bin.charCodeAt(i);
    return bytes.buffer;
}
function __bufToB64(buf) {
    var bytes = new Uint8Array(buf), s = '';
    for (var i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
    return btoa(s);
}
/** 递归把 ArrayBuffer/TypedArray/Map 转成可 JSON 的形态 */
function __pack(v, depth) {
    depth = depth || 0;
    if (depth > 12 || v === null || v === undefined) return v === undefined ? null : v;
    if (v instanceof ArrayBuffer) return { $b64: __bufToB64(v) };
    if (ArrayBuffer.isView(v)) return { $b64: __bufToB64(v.buffer.slice(v.byteOffset, v.byteOffset + v.byteLength)) };
    if (v instanceof Map) { var mm = []; v.forEach(function (val, key) { mm.push([__pack(key, depth + 1), __pack(val, depth + 1)]); }); return { $map: mm }; }
    if (Array.isArray(v)) return v.map(function (x) { return __pack(x, depth + 1); });
    if (typeof v === 'function') return null;
    if (typeof v === 'object') {
        var o = {};
        for (var k in v) { if (Object.prototype.hasOwnProperty.call(v, k)) o[k] = __pack(v[k], depth + 1); }
        return o;
    }
    if (typeof v === 'number' && !isFinite(v)) return null;
    return v;
}
/** 调用 Kotlin 宿主，返回值中的 {$b64:...} 自动还原为 ArrayBuffer */
function __host(json) {
    var s = window.GJBridge ? window.GJBridge.call(json) : null;
    if (s === null || s === undefined || s === '') return null;
    try {
        return JSON.parse(s, function (k, v) {
            if (v && typeof v === 'object' && !Array.isArray(v) && typeof v.$b64 === 'string') return __b64ToBuf(v.$b64);
            return v;
        });
    } catch (e) {
        return s;
    }
}

var __ASYNC_METHODS = {
    showMessage: 1, launchUrl: 1, copyText: 1, setClipboard: 1, showDialog: 1,
    showInputDialog: 1, showSelectDialog: 1, showLoading: 1, dismissLoading: 1,
    saveImage: 1, continueRead: 1, login: 1, logout: 1, showComic: 1
};

function sendMessage(msg) {
    if (!msg || typeof msg !== 'object') return null;
    var method = msg.method;
    if (method === 'delay') {
        return new Promise(function (resolve) { __nativeTimeout(resolve, Math.max(0, msg.time || 0)); });
    }
    var result;
    try {
        result = __host(JSON.stringify(__pack(msg)));
    } catch (e) {
        result = null;
    }
    if (__ASYNC_METHODS[method]) return Promise.resolve(result);
    return result;
}

var setTimeout = function (callback, delay) { return __nativeTimeout(callback, delay); };
var setInterval = function (callback, delay) { return __nativeSetInterval(callback, delay); };

/*
 * compute 由本文件下方的 Venera 官方库定义：compute(func, ...args)，宿主侧串行执行。
 * 宿主同时兼容 function/args 与早期的 script/input 两种字段。
 */

/*
Venera JavaScript Library

This library provides a set of APIs for interacting with the Venera app.
*/

/**
 * @function sendMessage
 * @global
 * @param {Object} message
 * @returns {any}
 */

/**
 * Set a timeout to execute a callback function after a specified delay.
 * @param callback {Function}
 * @param delay {number} - delay in milliseconds
 */

/// encode, decode, hash, decrypt
let Convert = {
    /**
     * @param str {string}
     * @returns {ArrayBuffer}
     */
    encodeUtf8: (str) => {
        return sendMessage({
            method: "convert",
            type: "utf8",
            value: str,
            isEncode: true
        });
    },

    /**
     * @param value {ArrayBuffer}
     * @returns {string}
     */
    decodeUtf8: (value) => {
        return sendMessage({
            method: "convert",
            type: "utf8",
            value: value,
            isEncode: false
        });
    },

    /**
     * @param str {string}
     * @returns {ArrayBuffer}
     */
    encodeGbk: (str) => {
        return sendMessage({
            method: "convert",
            type: "gbk",
            value: str,
            isEncode: true
        });
    },

    /**
     * @param value {ArrayBuffer}
     * @returns {string}
     */
    decodeGbk: (value) => {
        return sendMessage({
            method: "convert",
            type: "gbk",
            value: value,
            isEncode: false
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @returns {string}
     */
    encodeBase64: (value) => {
        return sendMessage({
            method: "convert",
            type: "base64",
            value: value,
            isEncode: true
        });
    },

    /**
     * @param {string} value
     * @returns {ArrayBuffer}
     */
    decodeBase64: (value) => {
        return sendMessage({
            method: "convert",
            type: "base64",
            value: value,
            isEncode: false
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @returns {ArrayBuffer}
     */
    md5: (value) => {
        return sendMessage({
            method: "convert",
            type: "md5",
            value: value,
            isEncode: true
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @returns {ArrayBuffer}
     */
    sha1: (value) => {
        return sendMessage({
            method: "convert",
            type: "sha1",
            value: value,
            isEncode: true
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @returns {ArrayBuffer}
     */
    sha256: (value) => {
        return sendMessage({
            method: "convert",
            type: "sha256",
            value: value,
            isEncode: true
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @returns {ArrayBuffer}
     */
    sha512: (value) => {
        return sendMessage({
            method: "convert",
            type: "sha512",
            value: value,
            isEncode: true
        });
    },

    /**
     * @param key {ArrayBuffer}
     * @param value {ArrayBuffer}
     * @param hash {string} - md5, sha1, sha256, sha512
     * @returns {ArrayBuffer}
     */
    hmac: (key, value, hash) => {
        return sendMessage({
            method: "convert",
            type: "hmac",
            value: value,
            key: key,
            hash: hash,
            isEncode: true
        });
    },

    /**
     * @param key {ArrayBuffer}
     * @param value {ArrayBuffer}
     * @param hash {string} - md5, sha1, sha256, sha512
     * @returns {string} - hex string
     */
    hmacString: (key, value, hash) => {
        return sendMessage({
            method: "convert",
            type: "hmac",
            value: value,
            key: key,
            hash: hash,
            isEncode: true,
            isString: true
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @param {ArrayBuffer} key
     * @returns {ArrayBuffer}
     */
    decryptAesEcb: (value, key) => {
        return sendMessage({
            method: "convert",
            type: "aes-ecb",
            value: value,
            key: key,
            isEncode: false
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @param {ArrayBuffer} key
     * @param {ArrayBuffer} iv
     * @returns {ArrayBuffer}
     */
    decryptAesCbc: (value, key, iv) => {
        return sendMessage({
            method: "convert",
            type: "aes-cbc",
            value: value,
            key: key,
            iv: iv,
            isEncode: false
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @param {ArrayBuffer} key
     * @param {number} blockSize
     * @returns {ArrayBuffer}
     */
    decryptAesCfb: (value, key, blockSize) => {
        return sendMessage({
            method: "convert",
            type: "aes-cfb",
            value: value,
            key: key,
            blockSize: blockSize,
            isEncode: false
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @param {ArrayBuffer} key
     * @param {number} blockSize
     * @returns {ArrayBuffer}
     */
    decryptAesOfb: (value, key, blockSize) => {
        return sendMessage({
            method: "convert",
            type: "aes-ofb",
            value: value,
            key: key,
            blockSize: blockSize,
            isEncode: false
        });
    },

    /**
     * @param {ArrayBuffer} value
     * @param {ArrayBuffer} key
     * @returns {ArrayBuffer}
     */
    decryptRsa: (value, key) => {
        return sendMessage({
            method: "convert",
            type: "rsa",
            value: value,
            key: key,
            isEncode: false
        });
    },
    /** Encode bytes to hex string
     * @param bytes {ArrayBuffer}
     * @return {string}
     */
    hexEncode: (bytes) => {
        const hexDigits = '0123456789abcdef';
        const view = new Uint8Array(bytes);
        let charCodes = new Uint8Array(view.length * 2);
        let j = 0;

        for (let i = 0; i < view.length; i++) {
            let byte = view[i];
            charCodes[j++] = hexDigits.charCodeAt((byte >> 4) & 0xF);
            charCodes[j++] = hexDigits.charCodeAt(byte & 0xF);
        }

        return String.fromCharCode(...charCodes);
    },
}

/**
 * create a time-based uuid
 *
 * Note: the engine will generate a new uuid every time it is called
 *
 * To get the same uuid, please save it to the local storage
 *
 * @returns {string}
 */
function createUuid() {
    return sendMessage({
        method: "uuid"
    });
}

/**
 * Generate a random integer between min and max
 * @param min {number}
 * @param max {number}
 * @returns {number}
 */
function randomInt(min, max) {
    return sendMessage({
        method: 'random',
        type: 'int',
        min: min,
        max: max
    });
}

/**
 * Generate a random double between min and max
 * @param min {number}
 * @param max {number}
 * @returns {number}
 */
function randomDouble(min, max) {
    return sendMessage({
        method: 'random',
        type: 'double',
        min: min,
        max: max
    });
}

/**
 * Create a cookie object.
 * @param name {string}
 * @param value {string}
 * @param domain {string}
 * @constructor
 */
function Cookie({name, value, domain}) {
    this.name = name;
    this.value = value;
    this.domain = domain;
}

/**
 * Network object for sending HTTP requests and managing cookies.
 * @namespace Network
 */
let Network = {
    /**
     * Sends an HTTP request.
     * @param {string} method - The HTTP method (e.g., GET, POST, PUT, PATCH, DELETE).
     * @param {string} url - The URL to send the request to.
     * @param {Object} headers - The headers to include in the request.
     * @param data - The data to send with the request.
     * @returns {Promise<{status: number, headers: {}, body: ArrayBuffer}>} The response from the request.
     */
    async fetchBytes(method, url, headers, data) {
        let result = await sendMessage({
            method: 'http',
            http_method: method,
            bytes: true,
            url: url,
            headers: headers,
            data: data,
        });

        if (result.error) {
            throw result.error;
        }

        return result;
    },

    /**
     * Sends an HTTP request.
     * @param {string} method - The HTTP method (e.g., GET, POST, PUT, PATCH, DELETE).
     * @param {string} url - The URL to send the request to.
     * @param {Object} headers - The headers to include in the request.
     * @param data - The data to send with the request.
     * @returns {Promise<{status: number, headers: {}, body: string}>} The response from the request.
     */
    async sendRequest(method, url, headers, data) {
        let result = await sendMessage({
            method: 'http',
            http_method: method,
            url: url,
            headers: headers,
            data: data,
        });

        if (result.error) {
            throw result.error;
        }

        return result;
    },

    /**
     * Sends an HTTP GET request.
     * @param {string} url - The URL to send the request to.
     * @param {Object} headers - The headers to include in the request.
     * @returns {Promise<{status: number, headers: {}, body: string}>} The response from the request.
     */
    async get(url, headers) {
        return this.sendRequest('GET', url, headers);
    },

    /**
     * Sends an HTTP POST request.
     * @param {string} url - The URL to send the request to.
     * @param {Object} headers - The headers to include in the request.
     * @param data - The data to send with the request.
     * @returns {Promise<{status: number, headers: {}, body: string}>} The response from the request.
     */
    async post(url, headers, data) {
        return this.sendRequest('POST', url, headers, data);
    },

    /**
     * Sends an HTTP PUT request.
     * @param {string} url - The URL to send the request to.
     * @param {Object} headers - The headers to include in the request.
     * @param data - The data to send with the request.
     * @returns {Promise<{status: number, headers: {}, body: string}>} The response from the request.
     */
    async put(url, headers, data) {
        return this.sendRequest('PUT', url, headers, data);
    },

    /**
     * Sends an HTTP PATCH request.
     * @param {string} url - The URL to send the request to.
     * @param {Object} headers - The headers to include in the request.
     * @param data - The data to send with the request.
     * @returns {Promise<{status: number, headers: {}, body: string}>} The response from the request.
     */
    async patch(url, headers, data) {
        return this.sendRequest('PATCH', url, headers, data);
    },

    /**
     * Sends an HTTP DELETE request.
     * @param {string} url - The URL to send the request to.
     * @param {Object} headers - The headers to include in the request.
     * @returns {Promise<{status: number, headers: {}, body: string}>} The response from the request.
     */
    async delete(url, headers) {
        return this.sendRequest('DELETE', url, headers);
    },

    /**
     * Sets cookies for a specific URL.
     * @param {string} url - The URL to set the cookies for.
     * @param {Cookie[]} cookies - The cookies to set.
     */
    setCookies(url, cookies) {
        sendMessage({
            method: 'cookie',
            function: 'set',
            url: url,
            cookies: cookies,
        });
    },

    /**
     * Retrieves cookies for a specific URL.
     * @param {string} url - The URL to get the cookies from.
     * @returns {Promise<Cookie[]>} The cookies for the given URL.
     */
    getCookies(url) {
        return sendMessage({
            method: 'cookie',
            function: 'get',
            url: url,
        });
    },

    /**
     * Deletes cookies for a specific URL.
     * @param {string} url - The URL to delete the cookies from.
     */
    deleteCookies(url) {
        sendMessage({
            method: 'cookie',
            function: 'delete',
            url: url,
        });
    },
};

/**
 * [fetch] function for sending HTTP requests. Same api as the browser fetch.
 * @param url {string}
 * @param [options] {{method?: string, headers?: Object, body?: any}}
 * @returns {Promise<{ok: boolean, status: number, statusText: string, headers: {}, arrayBuffer: (function(): Promise<ArrayBuffer>), text: (function(): Promise<string>), json: (function(): Promise<any>)}>}
 * @since 1.2.0
 */
async function fetch(url, options) {
    let method = 'GET';
    let headers = {};
    let data = null;

    if (options) {
        method = options.method || method;
        headers = options.headers || headers;
        data = options.body || data;
    }

    let result = await Network.fetchBytes(method, url, headers, data);

    return {
        ok: result.status >= 200 && result.status < 300,
        status: result.status,
        statusText: '',
        headers: result.headers,
        arrayBuffer: async () => result.body,
        text: async () => Convert.decodeUtf8(result.body),
        json: async () => JSON.parse(Convert.decodeUtf8(result.body)),
    }
}

/**
 * HtmlDocument class for parsing HTML and querying elements.
 */
class HtmlDocument {
    static _key = 0;

    key = 0;

    /**
     * Constructor for HtmlDocument.
     * @param {string} html - The HTML string to parse.
     */
    constructor(html) {
        this.key = HtmlDocument._key;
        HtmlDocument._key++;
        sendMessage({
            method: "html",
            function: "parse",
            key: this.key,
            data: html
        })
    }

    /**
     * Query a single element from the HTML document.
     * @param {string} query - The query string.
     * @returns {HtmlElement | null} The first matching element.
     */
    querySelector(query) {
        let k = sendMessage({
            method: "html",
            function: "querySelector",
            key: this.key,
            query: query
        })
        if(k == null) return null;
        return new HtmlElement(k, this.key);
    }

    /**
     * Query all matching elements from the HTML document.
     * @param {string} query - The query string.
     * @returns {HtmlElement[]} An array of matching elements.
     */
    querySelectorAll(query) {
        let ks = sendMessage({
            method: "html",
            function: "querySelectorAll",
            key: this.key,
            query: query
        })
        return ks.map(k => new HtmlElement(k, this.key));
    }

    /**
     * Dispose the HTML document.
     * This should be called when the document is no longer needed.
     */
    dispose() {
        sendMessage({
            method: "html",
            function: "dispose",
            key: this.key
        })
    }

    /**
     * Get the element by its id.
     * @param id {string}
     * @returns {HtmlElement|null}
     */
    getElementById(id) {
        let k = sendMessage({
            method: "html",
            function: "getElementById",
            key: this.key,
            id: id
        })
        if(k == null) return null;
        return new HtmlElement(k, this.key);
    }
}

/**
 * HtmlDom class for interacting with HTML elements.
 */
class HtmlElement {
    key = 0;

    doc = 0;

    /**
     * Constructor for HtmlDom.
     * @param {number} k - The key of the element.
     * @param {number} doc - The key of the document.
     */
    constructor(k, doc) {
        this.key = k;
        this.doc = doc;
    }

    /**
     * Get the text content of the element.
     * @returns {string} The text content.
     */
    get text() {
        return sendMessage({
            method: "html",
            function: "getText",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Get the attributes of the element.
     * @returns {Object} The attributes.
     */
    get attributes() {
        return sendMessage({
            method: "html",
            function: "getAttributes",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Query a single element from the current element.
     * @param {string} query - The query string.
     * @returns {HtmlElement} The first matching element.
     */
    querySelector(query) {
        let k = sendMessage({
            method: "html",
            function: "dom_querySelector",
            key: this.key,
            query: query,
            doc: this.doc,
        })
        if(k == null) return null;
        return new HtmlElement(k, this.doc);
    }

    /**
     * Query all matching elements from the current element.
     * @param {string} query - The query string.
     * @returns {HtmlElement[]} An array of matching elements.
     */
    querySelectorAll(query) {
        let ks = sendMessage({
            method: "html",
            function: "dom_querySelectorAll",
            key: this.key,
            query: query,
            doc: this.doc,
        })
        return ks.map(k => new HtmlElement(k, this.doc));
    }

    /**
     * Get the children of the current element.
     * @returns {HtmlElement[]} An array of child elements.
     */
    get children() {
        let ks = sendMessage({
            method: "html",
            function: "getChildren",
            key: this.key,
            doc: this.doc,
        })
        return ks.map(k => new HtmlElement(k, this.doc));
    }

    /**
     * Get the nodes of the current element.
     * @returns {HtmlNode[]} An array of nodes.
     */
    get nodes() {
        let ks = sendMessage({
            method: "html",
            function: "getNodes",
            key: this.key,
            doc: this.doc,
        })
        return ks.map(k => new HtmlNode(k, this.doc));
    }

    /**
     * Get inner HTML of the element.
     * @returns {string} The inner HTML.
     */
    get innerHTML() {
        return sendMessage({
            method: "html",
            function: "getInnerHTML",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Get parent element of the element. If the element has no parent, return null.
     * @returns {HtmlElement|null}
     */
    get parent() {
        let k = sendMessage({
            method: "html",
            function: "getParent",
            key: this.key,
            doc: this.doc,
        })
        if(k == null) return null;
        return new HtmlElement(k, this.doc);
    }

    /**
     * Get class names of the element.
     * @returns {string[]} An array of class names.
     */
    get classNames() {
        return sendMessage({
            method: "html",
            function: "getClassNames",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Get id of the element.
     * @returns {string | null} The id of the element.
     */
    get id() {
        return sendMessage({
            method: "html",
            function: "getId",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Get local name of the element.
     * @returns {string} The tag name of the element.
     */
    get localName() {
        return sendMessage({
            method: "html",
            function: "getLocalName",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Get the previous sibling element of the element. If the element has no previous sibling, return null.
     * @returns {HtmlElement|null}
     */
    get previousElementSibling() {
        let k = sendMessage({
            method: "html",
            function: "getPreviousSibling",
            key: this.key,
            doc: this.doc,
        })
        if(k == null) return null;
        return new HtmlElement(k, this.doc);
    }

    /**
     * Get the next sibling element of the element. If the element has no next sibling, return null.
     * @returns {HtmlElement|null}
     */
    get nextElementSibling() {
        let k = sendMessage({
            method: "html",
            function: "getNextSibling",
            key: this.key,
            doc: this.doc,
        })
        if (k == null) return null;
        return new HtmlElement(k, this.doc);
    }
}

class HtmlNode {
    key = 0;

    doc = 0;

    constructor(k, doc) {
        this.key = k;
        this.doc = doc;
    }

    /**
     * Get the text content of the node.
     * @returns {string} The text content.
     */
    get text() {
        return sendMessage({
            method: "html",
            function: "node_text",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Get the type of the node.
     * @returns {string} The type of the node. ("text", "element", "comment", "document", "unknown")
     */
    get type() {
        return sendMessage({
            method: "html",
            function: "node_type",
            key: this.key,
            doc: this.doc,
        })
    }

    /**
     * Convert the node to an HtmlElement. If the node is not an element, return null.
     * @returns {HtmlElement|null}
     */
    toElement() {
        let k = sendMessage({
            method: "html",
            function: "node_toElement",
            key: this.key,
            doc: this.doc,
        })
        if(k == null) return null;
        return new HtmlElement(k, this.doc);
    }
}

function log(level, title, content) {
    sendMessage({
        method: 'log',
        level: level,
        title: title,
        content: content,
    })
}

let console = {
    log: (content) => {
        log('info', 'JS Console', content)
    },
    warn: (content) => {
        log('warning', 'JS Console', content)
    },
    error: (content) => {
        log('error', 'JS Console', content)
    },
};

/**
 * Create a comic object
 * @param id {string}
 * @param title {string}
 * @param subtitle {string}
 * @param subTitle {string} - equal to subtitle
 * @param cover {string}
 * @param tags {string[]}
 * @param description {string}
 * @param maxPage {number?}
 * @param language {string?}
 * @param favoriteId {string?} - Only set this field if the comic is from favorites page
 * @param stars {number?} - 0-5, double
 * @constructor
 */
function Comic({id, title, subtitle, subTitle, cover, tags, description, maxPage, language, favoriteId, stars}) {
    this.id = id;
    this.title = title;
    this.subtitle = subtitle;
    this.subTitle = subTitle;
    this.cover = cover;
    this.tags = tags;
    this.description = description;
    this.maxPage = maxPage;
    this.language = language;
    this.favoriteId = favoriteId;
    this.stars = stars;
}

/**
 * Create a comic details object
 * @param title {string}
 * @param subtitle {string}
 * @param subTitle {string} - equal to subtitle
 * @param cover {string}
 * @param description {string?}
 * @param tags {Map<string, string[]> | {} | null | undefined}
 * @param chapters {Map<string, string> | {} | null | undefined} - key: chapter id, value: chapter title
 * @param isFavorite {boolean | null | undefined} - favorite status.
 * @param subId {string?} - a param which is passed to comments api
 * @param thumbnails {string[]?} - for multiple page thumbnails, set this to null, and use `loadThumbnails` api to load thumbnails
 * @param recommend {Comic[]?} - related comics
 * @param commentCount {number?}
 * @param likesCount {number?}
 * @param isLiked {boolean?}
 * @param uploader {string?}
 * @param updateTime {string?}
 * @param uploadTime {string?}
 * @param url {string?}
 * @param stars {number?} - 0-5, double
 * @param maxPage {number?}
 * @param comments {Comment[]?}- `since 1.0.7` App will display comments in the details page.
 * @constructor
 */
function ComicDetails({title, subtitle, subTitle, cover, description, tags, chapters, isFavorite, subId, thumbnails, recommend, commentCount, likesCount, isLiked, uploader, updateTime, uploadTime, url, stars, maxPage, comments}) {
    this.title = title;
    this.subtitle = subtitle ?? subTitle;
    this.cover = cover;
    this.description = description;
    this.tags = tags;
    this.chapters = chapters;
    this.isFavorite = isFavorite;
    this.subId = subId;
    this.thumbnails = thumbnails;
    this.recommend = recommend;
    this.commentCount = commentCount;
    this.likesCount = likesCount;
    this.isLiked = isLiked;
    this.uploader = uploader;
    this.updateTime = updateTime;
    this.uploadTime = uploadTime;
    this.url = url;
    this.stars = stars;
    this.maxPage = maxPage;
    this.comments = comments;
}

/**
 * Create a comment object
 * @param userName {string}
 * @param avatar {string?}
 * @param content {string}
 * @param time {string?}
 * @param replyCount {number?}
 * @param id {string?}
 * @param isLiked {boolean?}
 * @param score {number?}
 * @param voteStatus {number?} - 1: upvote, -1: downvote, 0: none
 * @constructor
 */
function Comment({userName, avatar, content, time, replyCount, id, isLiked, score, voteStatus}) {
    this.userName = userName;
    this.avatar = avatar;
    this.content = content;
    this.time = time;
    this.replyCount = replyCount;
    this.id = id;
    this.isLiked = isLiked;
    this.score = score;
    this.voteStatus = voteStatus;
}

/**
 * Create image loading config
 * @param url {string?}
 * @param method {string?} - http method, uppercase
 * @param data {any} - request data, may be null
 * @param headers {Object?} - request headers
 * @param onResponse {((ArrayBuffer) => ArrayBuffer)?} - modify response data
 * @param modifyImage {string?}
 *  A js script string.
 *  The script will be executed in a new Isolate.
 *  A function named `modifyImage` should be defined in the script, which receives an [Image] as the only argument, and returns an [Image]..
 * @param onLoadFailed {(() => ImageLoadingConfig)?} - called when the image loading failed
 * @constructor
 * @since 1.0.5
 *
 * To keep the compatibility with the old version, do not use the constructor. Consider creating a new object with the properties directly.
 */
function ImageLoadingConfig({url, method, data, headers, onResponse, modifyImage, onLoadFailed}) {
    this.url = url;
    this.method = method;
    this.data = data;
    this.headers = headers;
    this.onResponse = onResponse;
    this.modifyImage = modifyImage;
    this.onLoadFailed = onLoadFailed;
}

class ComicSource {
    name = ""

    key = ""

    version = ""

    minAppVersion = ""

    url = ""

    /**
     * load data with its key
     * @param {string} dataKey
     * @returns {any}
     */
    loadData(dataKey) {
        return sendMessage({
            method: 'load_data',
            key: this.key,
            data_key: dataKey
        })
    }

    /**
     * load a setting with its key
     * @param key {string}
     * @returns {any}
     */
    loadSetting(key) {
        var v = sendMessage({
            method: 'load_setting',
            key: this.key,
            setting_key: key
        })
        if (v === null || v === undefined) {
            // GJ comic：宿主只返回用户已保存的值，未保存时回落到脚本自己声明的默认值
            var def = this.settings && this.settings[key] ? this.settings[key].default : undefined
            if (def !== undefined) return def
        }
        return v
    }

    /**
     * save a setting with its key
     * GJ comic：脚本侧改设置的通道，宿主写入后 loadSetting() 能立刻读回新值
     * @param key {string}
     * @param value {any}
     */
    saveSetting(key, value) {
        return sendMessage({
            method: 'save_setting',
            key: this.key,
            setting_key: key,
            value: value === undefined ? null : value
        })
    }

    /**
     * save data
     * @param {string} dataKey
     * @param data
     */
    saveData(dataKey, data) {
        return sendMessage({
            method: 'save_data',
            key: this.key,
            data_key: dataKey,
            data: data
        })
    }

    /**
     * delete data
     * @param {string} dataKey
     */
    deleteData(dataKey) {
        return sendMessage({
            method: 'delete_data',
            key: this.key,
            data_key: dataKey,
        })
    }

    /**
     *
     * @returns {boolean}
     */
    get isLogged() {
        return sendMessage({
            method: 'isLogged',
            key: this.key,
        });
    }

    translation = {}

    /**
     * Translate given string with the current locale using the translation object.
     * @param key {string}
     * @returns {string}
     * @since 1.2.5
     */
    translate(key) {
        let locale = APP.locale;
        return this.translation[locale]?.[key] ?? key;
    }

    init() { }

    static sources = {}
}

/// A reference to dart object.
/// The api can only be used in the comic.onImageLoad.modifyImage function
class Image {
    key = 0;

    constructor(key) {
        this.key = key;
    }

    /**
     * Copy the specified range of the image
     * @param x
     * @param y
     * @param width
     * @param height
     * @returns {Image|null}
     */
    copyRange(x, y, width, height) {
        let key = sendMessage({
            method: "image",
            function: "copyRange",
            key: this.key,
            x: x,
            y: y,
            width: width,
            height: height
        })
        if(key == null) return null;
        return new Image(key);
    }

    /**
     * Copy the image and rotate 90 degrees
     * @returns {Image|null}
     */
    copyAndRotate90() {
        let key = sendMessage({
            method: "image",
            function: "copyAndRotate90",
            key: this.key
        })
        if(key == null) return null;
        return new Image(key);
    }

    /**
     * fill [image] to this image at (x, y)
     * @param x
     * @param y
     * @param image
     */
    fillImageAt(x, y, image) {
        sendMessage({
            method: "image",
            function: "fillImageAt",
            key: this.key,
            x: x,
            y: y,
            image: image.key
        })
    }

    /**
     * fill [image] with range(srcX, srcY, width, height) to this image at (x, y)
     * @param x
     * @param y
     * @param image
     * @param srcX
     * @param srcY
     * @param width
     * @param height
     */
    fillImageRangeAt(x, y, image, srcX, srcY, width, height) {
        sendMessage({
            method: "image",
            function: "fillImageRangeAt",
            key: this.key,
            x: x,
            y: y,
            image: image.key,
            srcX: srcX,
            srcY: srcY,
            width: width,
            height: height
        })
    }

    get width() {
        return sendMessage({
            method: "image",
            function: "getWidth",
            key: this.key
        })
    }

    get height() {
        return sendMessage({
            method: "image",
            function: "getHeight",
            key: this.key
        })
    }

    static empty(width, height) {
        let key = sendMessage({
            method: "image",
            function: "emptyImage",
            width: width,
            height: height
        })
        return new Image(key);
    }
}

/**
 * UI related apis
 * @since 1.2.0
 */
let UI = {
    /**
     * Show a message
     * @param message {string}
     */
    showMessage: (message) => {
        sendMessage({
            method: 'UI',
            function: 'showMessage',
            message: message,
        })
    },

    /**
     * Show a dialog. Any action will close the dialog.
     * @param title {string}
     * @param content {string}
     * @param actions {{text:string, callback: () => void | Promise<void>, style: "text"|"filled"|"danger"}[]} - If callback returns a promise, the button will show a loading indicator until the promise is resolved.
     * @returns {Promise<void>} - Resolved when the dialog is closed.
     * @since 1.2.1
     */
    showDialog: (title, content, actions) => {
        sendMessage({
            method: 'UI',
            function: 'showDialog',
            title: title,
            content: content,
            actions: actions,
        })
    },

    /**
     * Open [url] in external browser
     * @param url {string}
     */
    launchUrl: (url) => {
        sendMessage({
            method: 'UI',
            function: 'launchUrl',
            url: url,
        })
    },

    /**
     * Show a loading dialog.
     * @param onCancel {() => void | null | undefined} - Called when the loading dialog is canceled. If [onCancel] is null, the dialog cannot be canceled by the user.
     * @returns {number} - A number that can be used to cancel the loading dialog.
     * @since 1.2.1
     */
    showLoading: (onCancel) => {
        return sendMessage({
            method: 'UI',
            function: 'showLoading',
            onCancel: onCancel
        })
    },

    /**
     * Cancel a loading dialog.
     * @param id {number} - returned by [showLoading]
     * @since 1.2.1
     */
    cancelLoading: (id) => {
        sendMessage({
            method: 'UI',
            function: 'cancelLoading',
            id: id
        })
    },

    /**
     * Show an input dialog
     * @param title {string}
     * @param validator {(string) => string | null | undefined} - A function that validates the input. If the function returns a string, the dialog will show the error message.
     * @param image {string | ArrayBuffer | null | undefined} - Since 1.4.6, you can pass an image url to show an image in the dialog. Since 1.5.3, you can also pass an ArrayBuffer to show a custom image.
     * @returns {Promise<string | null>} - The input value. If the dialog is canceled, return null.
     */
    showInputDialog: (title, validator, image) => {
        return sendMessage({
            method: 'UI',
            function: 'showInputDialog',
            title: title,
            image: image,
            validator: validator
        })
    },

    /**
     * Show a select dialog
     * @param title {string}
     * @param options {string[]}
     * @param initialIndex {number?}
     * @returns {Promise<number | null>} - The selected index. If the dialog is canceled, return null.
     */
    showSelectDialog: (title, options, initialIndex) => {
        return sendMessage({
            method: 'UI',
            function: 'showSelectDialog',
            title: title,
            options: options,
            initialIndex: initialIndex
        })
    }
}

/**
 * App related apis
 * @since 1.2.1
 */
let APP = {
    /**
     * Get the app version
     * @returns {string} - The app version
     */
    get version() {
        return appVersion // defined in the engine
    },

    /**
     * Get current app locale
     * @returns {string} - The app locale, in the format of [languageCode]_[countryCode]
     */
    get locale() {
        return sendMessage({
            method: 'getLocale'
        })
    },

    /**
     * Get current running platform
     * @returns {string} - The platform name, "android", "ios", "windows", "macos", "linux"
     */
    get platform() {
        return sendMessage({
            method: 'getPlatform'
        })
    }
}

/**
 * Set clipboard text
 * @param text {string}
 * @returns {Promise<void>}
 * 
 * @since 1.3.4
 */
function setClipboard(text) {
    return sendMessage({
        method: 'setClipboard',
        text: text
    })
}

/**
 * Get clipboard text
 * @returns {Promise<string>}
 * 
 * @since 1.3.4
 */
function getClipboard() {
    return sendMessage({
        method: 'getClipboard'
    })
}

/**
 * Compute a function with arguments. The function will be executed in the engine pool which is not in the main thread.
 * @param func {string} - A js code string which can be evaluated to a function. The function will receive the args as its only argument.
 * @param args {any[]} - The arguments to pass to the function.
 * @returns {Promise<any>} - The result of the function.
 * @since 1.5.0
 */
function compute(func, ...args) {
    return sendMessage({
        method: 'compute',
        function: func,
        args: args
    })
}


/* ==== GJ comic 运行时后置：源注册与调用入口 ==== */
var __GJ_registry = [];
(function () {
    var Base = ComicSource;
    var Wrapped = class extends Base {
        constructor() {
            super();
            if (this !== undefined) __GJ_registry.push(this);
        }
    };
    window.ComicSource = Wrapped;
    ComicSource = Wrapped;
})();

function __GJ_reset() { __GJ_registry = []; }

/** 执行源脚本，返回登记到的源信息数组（JSON 字符串） */
function __GJ_load(code) {
    __GJ_reset();
    var err = null;
    // Venera 源脚本以「class Xxx extends ComicSource { ... }」声明结尾，自身不做实例化，
    // 这里按声明顺序提取类名逐个 new 出来，构造函数会把自己登记进 __GJ_registry。
    var bootNames = [];
    var bootRe = /(?:^|\n)\s*class\s+([A-Za-z_$][\w$]*)\s+extends\s+ComicSource/g;
    var bootMt;
    while ((bootMt = bootRe.exec(code)) !== null) bootNames.push(bootMt[1]);
    var boot = '';
    for (var bi = 0; bi < bootNames.length; bi++) {
        boot += '\n;try{new ' + bootNames[bi] + '();}catch(e){__GJ_bootError = e;}';
    }
    try {
        (new Function(code + boot + "\n//# sourceURL=gj-source.js"))();
    } catch (e) {
        err = String(e && e.stack ? e.stack : e);
    }
    var list = [];
    for (var i = 0; i < __GJ_registry.length; i++) {
        var s = __GJ_registry[i];
        try { if (typeof s.init === 'function') s.init(); } catch (e2) { }
        list.push({
            index: i,
            key: String(s.key || ''),
            name: String(s.name || ''),
            version: String(s.version || ''),
            url: String(s.url || ''),
            minAppVersion: String(s.minAppVersion || ''),
            // GJ comic：把脚本声明的设置项结构一并交给宿主，App 内才能画出「设置」界面
            settings: __GJ_settingsOf(s)
        });
    }
    return JSON.stringify({ ok: err === null, error: err, sources: list });
}

/**
 * 把脚本的 `settings` 声明整理成宿主可消费的数组：
 * [{ key, label, type, default, options: [{ value, text }] }]
 * 只保留可 JSON 序列化的字段，函数类校验器（validator）不参与序列化。
 */
function __GJ_settingsOf(s) {
    var out = [];
    try {
        var defs = s && s.settings ? s.settings : null;
        if (!defs || typeof defs !== 'object') return out;
        var keys = Object.keys(defs);
        for (var i = 0; i < keys.length; i++) {
            var k = keys[i];
            var d = defs[k];
            if (!d || typeof d !== 'object') continue;
            var opts = [];
            if (Array.isArray(d.options)) {
                for (var j = 0; j < d.options.length; j++) {
                    var o = d.options[j];
                    if (o === undefined || o === null) continue;
                    if (typeof o !== 'object') {
                        opts.push({ value: String(o), text: String(o) });
                        continue;
                    }
                    var ov = o.value === undefined || o.value === null ? '' : String(o.value);
                    var ot = o.text === undefined || o.text === null ? ov : String(o.text);
                    opts.push({ value: ov, text: ot });
                }
            }
            out.push({
                key: String(k),
                label: d.title === undefined || d.title === null ? String(k) : String(d.title),
                type: d.type === undefined || d.type === null ? 'input' : String(d.type),
                default: __GJ_jsonValue(d.default),
                options: opts
            });
        }
    } catch (e) { }
    return out;
}

/** 默认值只保留 JSON 原生类型，函数 / 循环引用等一律丢弃 */
function __GJ_jsonValue(v) {
    if (v === undefined || v === null) return null;
    var t = typeof v;
    if (t === 'string' || t === 'number' || t === 'boolean') return v;
    try { return JSON.parse(JSON.stringify(v)); } catch (e) { return null; }
}

function __GJ_get(key) {
    for (var i = 0; i < __GJ_registry.length; i++) {
        if (String(__GJ_registry[i].key) === String(key)) return __GJ_registry[i];
    }
    return null;
}

function __GJ_safe(v) {
    try { return JSON.stringify(__pack(v)); } catch (e) { return 'null'; }
}

/** explore 归一化：统一输出 [{title, comics:[{pathWord,title,cover,author,brief,tags,subtitle}]}] */
function __GJ_normExplore(raw) {
    var out = [];
    function pushComic(list, title, desc) {
        if (!list || !list.length) return;
        out.push({
            title: String(title || ('推荐' + (out.length + 1))),
            description: desc ? String(desc) : '',
            comics: list.map(function (c) {
                return {
                    id: String(c.id === undefined || c.id === null ? '' : c.id),
                    title: String(c.title || ''),
                    subtitle: String(c.subtitle || c.subTitle || ''),
                    cover: String(c.cover || ''),
                    description: String(c.description || ''),
                    tags: (c.tags || []).map(function (t) { return String(t); })
                };
            }).filter(function (c) { return c.id !== '' && c.title !== ''; })
        });
    }
    if (!raw) return out;
    if (Array.isArray(raw)) {
        for (var i = 0; i < raw.length; i++) {
            var part = raw[i];
            if (!part) continue;
            if (Array.isArray(part.comics)) pushComic(part.comics, part.title, part.description);
            else if (part.comics && typeof part.comics === 'object') {
                for (var k in part.comics) pushComic(part.comics[k], k);
            } else if (Array.isArray(part.parts)) {
                __GJ_normExplore(part.parts).forEach(function (p) { out.push(p); });
            }
        }
    } else if (typeof raw === 'object') {
        if (Array.isArray(raw.comics)) pushComic(raw.comics, raw.title, raw.description);
        else if (raw.comics && typeof raw.comics === 'object') {
            for (var k2 in raw.comics) pushComic(raw.comics[k2], k2);
        }
        if (Array.isArray(raw.parts)) {
            __GJ_normExplore(raw.parts).forEach(function (p) { out.push(p); });
        }
    }
    return out;
}

/** 章节 Map(组名 -> Map(id -> 名称)) 归一化 */
function __GJ_normChapters(chapters) {
    var out = [];
    if (!chapters) return out;
    var entries = [];
    if (chapters instanceof Map) chapters.forEach(function (v, k) { entries.push([k, v]); });
    else if (typeof chapters === 'object') { for (var k in chapters) entries.push([k, chapters[k]]); }
    for (var i = 0; i < entries.length; i++) {
        var name = String(entries[i][0] || '正文');
        var m = entries[i][1];
        var list = [];
        if (m instanceof Map) m.forEach(function (v, id) { list.push({ id: String(id), name: String(v) }); });
        else if (Array.isArray(m)) m.forEach(function (e) { list.push({ id: String(e.id), name: String(e.title || e.name) }); });
        else if (m && typeof m === 'object') { for (var id2 in m) list.push({ id: String(id2), name: String(m[id2]) }); }
        if (list.length) out.push({ name: name, chapters: list });
    }
    return out;
}

async function __GJ_invoke(key, action, argsJson) {
    var args = argsJson ? JSON.parse(argsJson) : {};
    var s = __GJ_get(key);
    if (!s) throw new Error('图源未加载：' + key);
    if (action === 'search') {
        if (!s.search || typeof s.search.load !== 'function') return __GJ_safe({ comics: [], maxPage: 1 });
        var r = await s.search.load(args.keyword, args.options || {}, args.page || 1);
        return __GJ_safe(r || { comics: [], maxPage: 1 });
    }
    if (action === 'explore') {
        var sections = [];
        var ex = s.explore || [];
        var exErr = null;
        for (var i = 0; i < ex.length; i++) {
            var part = ex[i];
            if (!part || typeof part.load !== 'function') continue;
            var raw;
            try {
                raw = await part.load(1);
            } catch (e) {
                // 分区失败不能静默吞掉，否则上层只看到「没有返回内容」而看不到真实原因
                if (!exErr) exErr = e;
                console.log('[GJ] explore part ' + i + ' error: ' + (e && e.message ? e.message : e));
                continue;
            }
            var norm = __GJ_normExplore(raw);
            for (var j = 0; j < norm.length; j++) {
                if (!norm[j].comics.length) continue;
                norm[j].title = norm[j].title === '推荐1' || norm[j].title === '推荐2' ? String(part.title || norm[j].title) : norm[j].title;
                sections.push(norm[j]);
            }
        }
        if (!sections.length && exErr) throw exErr;
        return __GJ_safe({ sections: sections });
    }
    if (action === 'detail') {
        if (!s.comic || typeof s.comic.loadInfo !== 'function') throw new Error('图源不支持详情');
        var info = await s.comic.loadInfo(args.id);
        return __GJ_safe({
            title: String(info.title || ''),
            subtitle: String(info.subtitle || info.subTitle || ''),
            cover: String(info.cover || ''),
            description: String(info.description || ''),
            tags: info.tags || {},
            updateTime: String(info.updateTime || ''),
            status: String(info.status || ''),
            chapters: __GJ_normChapters(info.chapters),
            commentCount: info.commentCount || 0
        });
    }
    if (action === 'pages') {
        if (!s.comic || typeof s.comic.loadEp !== 'function') throw new Error('图源不支持章节图片');
        var ep = await s.comic.loadEp(args.comicId, args.epId);
        var images = (ep && ep.images) ? ep.images.map(function (x) { return (typeof x === 'string') ? x : String(x && x.url ? x.url : ''); }).filter(function (x) { return x; }) : [];
        return __GJ_safe({ images: images });
    }
    if (action === 'categories') {
        var cat = s.category;
        var parts = [];
        if (cat && Array.isArray(cat.parts)) {
            for (var ci = 0; ci < cat.parts.length; ci++) {
                var cp = cat.parts[ci];
                if (!cp || cp.type === 'random') continue;
                var cats = Array.isArray(cp.categories) ? cp.categories.map(function (x) { return String(x); }) : [];
                var params = Array.isArray(cp.categoryParams) ? cp.categoryParams.map(function (x) { return String(x); }) : [];
                if (!cats.length) continue;
                parts.push({
                    name: String(cp.name || ''),
                    itemType: String(cp.itemType || 'category'),
                    groupParam: cp.groupParam === undefined || cp.groupParam === null ? '' : String(cp.groupParam),
                    categories: cats,
                    categoryParams: params
                });
            }
        }
        return __GJ_safe({ title: cat && cat.title ? String(cat.title) : '', parts: parts });
    }
    if (action === 'categoryComics') {
        var opts = Array.isArray(args.options) ? args.options : [];
        var cpage = args.page || 1;
        var craw;
        if (args.itemType === 'search') {
            if (!s.search || typeof s.search.load !== 'function') throw new Error('图源不支持该分类搜索');
            craw = await s.search.load(String(args.param === undefined || args.param === null ? '' : args.param), opts, cpage);
        } else {
            if (!s.categoryComics || typeof s.categoryComics.load !== 'function') throw new Error('图源不支持分类');
            craw = await s.categoryComics.load(
                args.category === undefined ? null : args.category,
                args.param === undefined ? null : args.param,
                opts,
                cpage
            );
        }
        var cgroups = __GJ_normExplore(craw);
        var ccomics = [];
        for (var cgi = 0; cgi < cgroups.length; cgi++) ccomics = ccomics.concat(cgroups[cgi].comics);
        var cmax = 0;
        if (craw && typeof craw === 'object' && craw.maxPage) cmax = Number(craw.maxPage) || 0;
        return __GJ_safe({ comics: ccomics, maxPage: cmax });
    }
    if (action === 'comments') {
        if (!s.comment || typeof s.comment.load !== 'function') return __GJ_safe({ comments: [] });
        var cr = await s.comment.load(args.comicId, args.subId || null, args.page || 1, null);
        return __GJ_safe(cr || { comments: [] });
    }
    throw new Error('未知动作：' + action);
}

function __GJ_call(callId, key, action, argsJson) {
    Promise.resolve()
        .then(function () { return __GJ_invoke(key, action, argsJson); })
        .then(function (res) { window.GJBridge.done(callId, res === undefined ? 'null' : res); })
        .catch(function (e) {
            var msg = String(e && e.message ? e.message : e);
            window.GJBridge.fail(callId, msg);
        });
}

// ---- 宿主 ↔ 脚本的 base64 传参通道 -------------------------------------------------
// 源脚本与调用参数可能含大量引号/换行/中文，直接拼进 evaluateJavascript 容易出错，
// 宿主统一用 Base64(UTF-8) 传入，这里解码后再交给 __GJ_load / __GJ_call。
function __GJ_b64utf8(b64) {
    var bin = atob(b64);
    var bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return new TextDecoder('utf-8').decode(bytes);
}
function __GJ_loadB64(b64) {
    return __GJ_load(__GJ_b64utf8(b64));
}
function __GJ_callB64(callId, key, action, b64) {
    return __GJ_call(callId, key, action, __GJ_b64utf8(b64));
}

/* ==== GJ comic 后置：compute 本地实现 ==== */
// Venera 官方 compute 要把脚本丢给宿主的多线程 worker 跑，而宿主的 WebView worker
// 必须回到主线程执行，主线程此时正同步等本次 JS 调用返回，会互相卡死。
// 这里改成在当前脚本引擎里直接执行：语义一致（返回 Promise），足够覆盖解密类需求。
function compute(func, ...args) {
    var fn;
    try {
        fn = eval('(' + String(func) + ')');
    } catch (e) {
        fn = eval(String(func));
    }
    if (typeof fn !== 'function') {
        return Promise.reject(new Error('compute 脚本没有返回处理函数'));
    }
    var input = args.length <= 1 ? args[0] : args;
    try {
        return Promise.resolve(fn(input));
    } catch (e) {
        return Promise.reject(e);
    }
}
