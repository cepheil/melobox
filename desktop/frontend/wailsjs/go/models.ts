export namespace collection {
	
	export class Choice {
	    song: string;
	    artist: string;
	    title: string;
	    file?: string;
	
	    static createFrom(source: any = {}) {
	        return new Choice(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.song = source["song"];
	        this.artist = source["artist"];
	        this.title = source["title"];
	        this.file = source["file"];
	    }
	}
	export class CloudCount {
	    store: string;
	    files: number;
	
	    static createFrom(source: any = {}) {
	        return new CloudCount(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.store = source["store"];
	        this.files = source["files"];
	    }
	}
	export class CloudFile {
	    store: string;
	    key: string;
	    size: number;
	
	    static createFrom(source: any = {}) {
	        return new CloudFile(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.store = source["store"];
	        this.key = source["key"];
	        this.size = source["size"];
	    }
	}
	export class Unsure {
	    song: string;
	    artist: string;
	    title: string;
	    album?: string;
	    durationMs?: number;
	    playlists: number[];
	    trackId: string;
	    fileKey: string;
	    others: string[];
	
	    static createFrom(source: any = {}) {
	        return new Unsure(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.song = source["song"];
	        this.artist = source["artist"];
	        this.title = source["title"];
	        this.album = source["album"];
	        this.durationMs = source["durationMs"];
	        this.playlists = source["playlists"];
	        this.trackId = source["trackId"];
	        this.fileKey = source["fileKey"];
	        this.others = source["others"];
	    }
	}
	export class Playlist {
	    id: string;
	    name: string;
	    source: string;
	    kind?: string;
	    created?: string;
	    tracks: string[];
	
	    static createFrom(source: any = {}) {
	        return new Playlist(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.name = source["name"];
	        this.source = source["source"];
	        this.kind = source["kind"];
	        this.created = source["created"];
	        this.tracks = source["tracks"];
	    }
	}
	export class PCFile {
	    path: string;
	    size: number;
	    key: string;
	
	    static createFrom(source: any = {}) {
	        return new PCFile(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.path = source["path"];
	        this.size = source["size"];
	        this.key = source["key"];
	    }
	}
	export class Track {
	    id: string;
	    format?: string;
	    title?: string;
	    artist?: string;
	    albumArtist?: string;
	    album?: string;
	    track?: number;
	    disc?: number;
	    year?: number;
	    genre?: string;
	    durationMs?: number;
	    state: string;
	    pc?: PCFile;
	    cloud?: CloudFile;
	    copies?: CloudFile[];
	    differs?: boolean;
	    playlists?: number[];
	    unsure?: boolean;
	    wanted?: string;
	
	    static createFrom(source: any = {}) {
	        return new Track(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.format = source["format"];
	        this.title = source["title"];
	        this.artist = source["artist"];
	        this.albumArtist = source["albumArtist"];
	        this.album = source["album"];
	        this.track = source["track"];
	        this.disc = source["disc"];
	        this.year = source["year"];
	        this.genre = source["genre"];
	        this.durationMs = source["durationMs"];
	        this.state = source["state"];
	        this.pc = this.convertValues(source["pc"], PCFile);
	        this.cloud = this.convertValues(source["cloud"], CloudFile);
	        this.copies = this.convertValues(source["copies"], CloudFile);
	        this.differs = source["differs"];
	        this.playlists = source["playlists"];
	        this.unsure = source["unsure"];
	        this.wanted = source["wanted"];
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	export class Collection {
	    root: string;
	    clouds: CloudCount[];
	    pcFiles: number;
	    cloudFiles: number;
	    tracks: Track[];
	    unreadable: number;
	    playlists: Playlist[];
	    saveError?: string;
	    copies: number;
	    copiesBytes: number;
	    unsure: Unsure[];
	    choices: Choice[];
	
	    static createFrom(source: any = {}) {
	        return new Collection(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.root = source["root"];
	        this.clouds = this.convertValues(source["clouds"], CloudCount);
	        this.pcFiles = source["pcFiles"];
	        this.cloudFiles = source["cloudFiles"];
	        this.tracks = this.convertValues(source["tracks"], Track);
	        this.unreadable = source["unreadable"];
	        this.playlists = this.convertValues(source["playlists"], Playlist);
	        this.saveError = source["saveError"];
	        this.copies = source["copies"];
	        this.copiesBytes = source["copiesBytes"];
	        this.unsure = this.convertValues(source["unsure"], Unsure);
	        this.choices = this.convertValues(source["choices"], Choice);
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	
	
	

}

export namespace library {
	
	export class Item {
	    key: string;
	    size: number;
	    status: string;
	    others?: string[];
	
	    static createFrom(source: any = {}) {
	        return new Item(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.key = source["key"];
	        this.size = source["size"];
	        this.status = source["status"];
	        this.others = source["others"];
	    }
	}

}

export namespace main {
	
	export class StorageView {
	    id: string;
	    name: string;
	    kind: string;
	    where: string;
	    endpoint: string;
	    accessKey: string;
	    provider: string;
	    region: string;
	    main: boolean;
	    saved: boolean;
	    limitGB: number;
	    phoneKey: boolean;
	
	    static createFrom(source: any = {}) {
	        return new StorageView(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.name = source["name"];
	        this.kind = source["kind"];
	        this.where = source["where"];
	        this.endpoint = source["endpoint"];
	        this.accessKey = source["accessKey"];
	        this.provider = source["provider"];
	        this.region = source["region"];
	        this.main = source["main"];
	        this.saved = source["saved"];
	        this.limitGB = source["limitGB"];
	        this.phoneKey = source["phoneKey"];
	    }
	}
	export class CollectionView {
	    id: string;
	    name: string;
	    storages: StorageView[];
	
	    static createFrom(source: any = {}) {
	        return new CollectionView(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.name = source["name"];
	        this.storages = this.convertValues(source["storages"], StorageView);
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	export class Exported {
	    path: string;
	    found: number;
	    total: number;
	
	    static createFrom(source: any = {}) {
	        return new Exported(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.path = source["path"];
	        this.found = source["found"];
	        this.total = source["total"];
	    }
	}
	export class ImportDone {
	    coll: collection.Collection;
	    added: string[];
	    same: string[];
	
	    static createFrom(source: any = {}) {
	        return new ImportDone(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.coll = this.convertValues(source["coll"], collection.Collection);
	        this.added = source["added"];
	        this.same = source["same"];
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	export class ImportRequest {
	    path: string;
	    text: string;
	    name: string;
	    titleFirst: boolean;
	    columns?: playlists.Columns;
	
	    static createFrom(source: any = {}) {
	        return new ImportRequest(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.path = source["path"];
	        this.text = source["text"];
	        this.name = source["name"];
	        this.titleFirst = source["titleFirst"];
	        this.columns = this.convertValues(source["columns"], playlists.Columns);
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	export class ImportView {
	    kind: string;
	    file: string;
	    from: string;
	    lines: number;
	    header: string[];
	    columns?: playlists.Columns;
	    skipped: string[];
	    skippedN: number;
	    playlists: playlists.Preview[];
	
	    static createFrom(source: any = {}) {
	        return new ImportView(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.kind = source["kind"];
	        this.file = source["file"];
	        this.from = source["from"];
	        this.lines = source["lines"];
	        this.header = source["header"];
	        this.columns = this.convertValues(source["columns"], playlists.Columns);
	        this.skipped = source["skipped"];
	        this.skippedN = source["skippedN"];
	        this.playlists = this.convertValues(source["playlists"], playlists.Preview);
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	export class Invite {
	    text: string;
	    qr: string;
	
	    static createFrom(source: any = {}) {
	        return new Invite(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.text = source["text"];
	        this.qr = source["qr"];
	    }
	}
	export class Left {
	    root: string;
	    store: string;
	
	    static createFrom(source: any = {}) {
	        return new Left(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.root = source["root"];
	        this.store = source["store"];
	    }
	}
	export class StoreError {
	    id: string;
	    error: string;
	
	    static createFrom(source: any = {}) {
	        return new StoreError(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.error = source["error"];
	    }
	}
	export class PlanView {
	    root: string;
	    example: string;
	    items: library.Item[];
	    new: number;
	    changed: number;
	    inCloud: number;
	    others: number;
	    othersBytes: number;
	    copy: boolean;
	    checked: string[];
	    failed: StoreError[];
	    allBytes: number;
	    upBytes: number;
	    upFiles: number;
	
	    static createFrom(source: any = {}) {
	        return new PlanView(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.root = source["root"];
	        this.example = source["example"];
	        this.items = this.convertValues(source["items"], library.Item);
	        this.new = source["new"];
	        this.changed = source["changed"];
	        this.inCloud = source["inCloud"];
	        this.others = source["others"];
	        this.othersBytes = source["othersBytes"];
	        this.copy = source["copy"];
	        this.checked = source["checked"];
	        this.failed = this.convertValues(source["failed"], StoreError);
	        this.allBytes = source["allBytes"];
	        this.upBytes = source["upBytes"];
	        this.upFiles = source["upFiles"];
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	export class PluginLog {
	    time: string;
	    plugin: string;
	    text: string;
	    error?: boolean;
	
	    static createFrom(source: any = {}) {
	        return new PluginLog(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.time = source["time"];
	        this.plugin = source["plugin"];
	        this.text = source["text"];
	        this.error = source["error"];
	    }
	}
	export class PluginRequest {
	    id: string;
	    kind: string;
	    path: string;
	    text: string;
	    url: string;
	    lang: string;
	
	    static createFrom(source: any = {}) {
	        return new PluginRequest(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.kind = source["kind"];
	        this.path = source["path"];
	        this.text = source["text"];
	        this.url = source["url"];
	        this.lang = source["lang"];
	    }
	}
	export class PluginsView {
	    root: string;
	    dev: boolean;
	    off: string[];
	    plugins: plugins.Info[];
	    log: PluginLog[];
	
	    static createFrom(source: any = {}) {
	        return new PluginsView(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.root = source["root"];
	        this.dev = source["dev"];
	        this.off = source["off"];
	        this.plugins = this.convertValues(source["plugins"], plugins.Info);
	        this.log = this.convertValues(source["log"], PluginLog);
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}
	export class ReadKey {
	    id: string;
	    accessKey: string;
	    secretKey: string;
	
	    static createFrom(source: any = {}) {
	        return new ReadKey(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.accessKey = source["accessKey"];
	        this.secretKey = source["secretKey"];
	    }
	}
	export class Sources {
	    musicFolder: string;
	    clouds: number;
	
	    static createFrom(source: any = {}) {
	        return new Sources(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.musicFolder = source["musicFolder"];
	        this.clouds = source["clouds"];
	    }
	}
	
	
	export class Usage {
	    objects: number;
	    bytes: number;
	    quota: number;
	    used: number;
	
	    static createFrom(source: any = {}) {
	        return new Usage(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.objects = source["objects"];
	        this.bytes = source["bytes"];
	        this.quota = source["quota"];
	        this.used = source["used"];
	    }
	}

}

export namespace playlists {
	
	export class Columns {
	    artist: number;
	    title: number;
	    album: number;
	    duration: number;
	    file: number;
	    playlist: number;
	
	    static createFrom(source: any = {}) {
	        return new Columns(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.artist = source["artist"];
	        this.title = source["title"];
	        this.album = source["album"];
	        this.duration = source["duration"];
	        this.file = source["file"];
	        this.playlist = source["playlist"];
	    }
	}
	export class Row {
	    artist: string;
	    title: string;
	    album?: string;
	    durationMs?: number;
	    file?: string;
	    state: string;
	
	    static createFrom(source: any = {}) {
	        return new Row(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.artist = source["artist"];
	        this.title = source["title"];
	        this.album = source["album"];
	        this.durationMs = source["durationMs"];
	        this.file = source["file"];
	        this.state = source["state"];
	    }
	}
	export class Preview {
	    name: string;
	    total: number;
	    found: number;
	    unsure: number;
	    none: number;
	    rows: Row[];
	
	    static createFrom(source: any = {}) {
	        return new Preview(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.name = source["name"];
	        this.total = source["total"];
	        this.found = source["found"];
	        this.unsure = source["unsure"];
	        this.none = source["none"];
	        this.rows = this.convertValues(source["rows"], Row);
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}

}

export namespace plugins {
	
	export class Info {
	    id: string;
	    name: string;
	    description: string;
	    icon: string;
	    iconPng?: string;
	    version: string;
	    kind: string;
	    input: string[];
	    files: string[];
	    urls: string[];
	    net: string[];
	    collection: boolean;
	    author?: string;
	    homepage?: string;
	    yours: boolean;
	    linked?: boolean;
	    dir: string;
	    error?: string;
	    installed?: string;
	
	    static createFrom(source: any = {}) {
	        return new Info(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.id = source["id"];
	        this.name = source["name"];
	        this.description = source["description"];
	        this.icon = source["icon"];
	        this.iconPng = source["iconPng"];
	        this.version = source["version"];
	        this.kind = source["kind"];
	        this.input = source["input"];
	        this.files = source["files"];
	        this.urls = source["urls"];
	        this.net = source["net"];
	        this.collection = source["collection"];
	        this.author = source["author"];
	        this.homepage = source["homepage"];
	        this.yours = source["yours"];
	        this.linked = source["linked"];
	        this.dir = source["dir"];
	        this.error = source["error"];
	        this.installed = source["installed"];
	    }
	}

}

export namespace upload {
	
	export class Current {
	    key: string;
	    size: number;
	    sent: number;
	
	    static createFrom(source: any = {}) {
	        return new Current(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.key = source["key"];
	        this.size = source["size"];
	        this.sent = source["sent"];
	    }
	}
	export class Failed {
	    key: string;
	    error: string;
	
	    static createFrom(source: any = {}) {
	        return new Failed(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.key = source["key"];
	        this.error = source["error"];
	    }
	}
	export class Progress {
	    state: string;
	    totalFiles: number;
	    doneFiles: number;
	    totalBytes: number;
	    sentBytes: number;
	    speed: number;
	    current: Current[];
	    failed: Failed[];
	
	    static createFrom(source: any = {}) {
	        return new Progress(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.state = source["state"];
	        this.totalFiles = source["totalFiles"];
	        this.doneFiles = source["doneFiles"];
	        this.totalBytes = source["totalBytes"];
	        this.sentBytes = source["sentBytes"];
	        this.speed = source["speed"];
	        this.current = this.convertValues(source["current"], Current);
	        this.failed = this.convertValues(source["failed"], Failed);
	    }
	
		convertValues(a: any, classs: any, asMap: boolean = false): any {
		    if (!a) {
		        return a;
		    }
		    if (a.slice && a.map) {
		        return (a as any[]).map(elem => this.convertValues(elem, classs));
		    } else if ("object" === typeof a) {
		        if (asMap) {
		            for (const key of Object.keys(a)) {
		                a[key] = new classs(a[key]);
		            }
		            return a;
		        }
		        return new classs(a);
		    }
		    return a;
		}
	}

}

export namespace yadisk {
	
	export class Code {
	    userCode: string;
	    url: string;
	    expiresIn: number;
	
	    static createFrom(source: any = {}) {
	        return new Code(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.userCode = source["userCode"];
	        this.url = source["url"];
	        this.expiresIn = source["expiresIn"];
	    }
	}

}

