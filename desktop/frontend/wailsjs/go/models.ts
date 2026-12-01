export namespace main {
	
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

}

