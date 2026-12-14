import fs from "node:fs";
import path from "node:path";
import {createRequire} from "node:module";
import {execFileSync} from "node:child_process";
import {publicEncrypt,randomBytes,createCipheriv} from "node:crypto";
import {tmpdir} from "node:os";

const adb=(...args)=>execFileSync("adb",["-d",...args],{encoding:"utf8",stdio:["ignore","pipe","pipe"]});
const app="dev.beterer.nuvio";
const folder="/sdcard/Android/data/"+app+"/files";
const alias=process.argv[2] || "lg-tv";
const cli=process.argv[3];
async function transfer(){
  const req=createRequire(path.join(cli,"@webos-tools/cli/package.json"));
  const {Client}=req("ssh2");
  const config=JSON.parse(fs.readFileSync(path.join(process.env.APPDATA,".webos/tv/novacom-devices.json")));
  const profile=config.find(d=>d.name===alias && d.username==="prisoner" && Number(d.port)===9922);
  if(!profile || !/^\d+\.\d+\.\d+\.\d+$/.test(profile.host)) throw Error();
  const file=profile.privateKey.openSsh;
  if(path.basename(file)!==file)throw Error();
  const key=fs.readFileSync(path.join(process.env.USERPROFILE,".ssh",file));
  const recipient=Buffer.from(adb("shell","cat",folder+"/import.pub").trim(),"base64");
  const pin=await new Promise((ok,fail)=>{
    let hostKey;
    const client=new Client();
    client.once("ready",()=>{client.end();ok(hostKey)}).on("error",fail).connect({
      host:profile.host, port:9922, username:"prisoner", privateKey:key, passphrase:profile.passphrase,
      readyTimeout:10000, hostVerifier:raw=>{
        if(raw.subarray(4,4+raw.readUInt32BE(0)).toString()!=="ssh-rsa")return false;
        hostKey=raw.toString("base64");return true;
      }
    });
  });
  const secret=randomBytes(32),nonce=randomBytes(12);
  const wrapped=publicEncrypt({key:recipient,type:"spki",format:"der",oaepHash:"sha256"},secret);
  const cipher=createCipheriv("aes-256-gcm",secret,nonce);
  const data=cipher.update(JSON.stringify({host:profile.host,pin,key:key.toString("base64"),phrase:profile.passphrase||""}));
  const temp=fs.mkdtempSync(path.join(tmpdir(),"nuvio-usb-"));
  const enc=path.join(temp,"pair.enc");
  try {
    fs.writeFileSync(enc,Buffer.concat([wrapped,nonce,data,cipher.final(),cipher.getAuthTag()]),{mode:0o600});
    adb("push",enc,folder+"/pair.enc");
    adb("shell","am","start","-n",app+"/.MainActivity");
    console.log("Encrypted envelope delivered. Check pairing in the app.");
  } finally {fs.rmSync(enc,{force:true});fs.rmdirSync(temp)}
}
transfer().catch(()=>{console.error("USB setup failed. Verify the app, USB connection and saved LG TV pairing.");process.exitCode=1});
