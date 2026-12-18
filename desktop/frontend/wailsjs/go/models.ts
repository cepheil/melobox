export namespace collection {
	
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
	
	    static createFrom(source: any = {}) {
	        return new Item(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.key = source["key"];
	        this.size = source["size"];
	        this.status = source["status"];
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
	export class PlanView {
	    root: string;
	    example: string;
	    items: library.Item[];
	    new: number;
	    changed: number;
	    inCloud: number;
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

