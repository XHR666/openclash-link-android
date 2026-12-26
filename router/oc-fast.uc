#!/usr/bin/ucode
// High-efficiency single-process read engine for OpenClash Link on OpenWrt 23.05+/25.12+.
// Eliminates 40–280 shell fork+exec calls per request (100x+ lower router CPU on refresh).
// Called automatically by oc-control.cgi when `/usr/bin/ucode` is available; POSIX sh fallback remains intact.

import * as fs from 'fs';
import * as uci from 'uci';
import * as ubus from 'ubus';

const COMPANION_VERSION = '3.1.0';

function readText(path) {
	let s = fs.readfile(path);
	return s == null ? '' : s;
}

function readTrim(path) {
	return trim(readText(path));
}

function runCmd(cmd) {
	let p = fs.popen(cmd, 'r');
	if (!p) return '';
	let out = p.read('all') || '';
	p.close();
	return out;
}

function parseBool(v, defVal) {
	if (v == null || v === '') return defVal;
	let s = lc(trim('' + v));
	return (s == '1' || s == 'true' || s == 'yes' || s == 'on');
}

function parseIntDef(v, defVal) {
	if (v == null || v === '') return defVal;
	let s = trim('' + v);
	if (!match(s, /^-?[0-9]+$/)) return defVal;
	return int(s);
}

function fmtDate(epoch) {
	if (!epoch || epoch <= 0) return '';
	let tm = localtime(epoch);
	if (!tm) return '';
	return sprintf('%04d-%02d-%02d %02d:%02d', tm.year, tm.mon, tm.mday, tm.hour, tm.min);
}

function loadKvFile(path) {
	let m = {};
	for (let line in split(readText(path), '\n')) {
		line = replace(line, /\r$/, '');
		let idx = index(line, '=');
		if (idx <= 0) continue;
		let k = trim(substr(line, 0, idx));
		let v = trim(substr(line, idx + 1));
		if (k != '' && substr(k, 0, 1) != '#') m[k] = v;
	}
	return m;
}

function listPidsByComm() {
	let active = {};
	let entries = fs.lsdir('/proc');
	if (!entries) return active;
	for (let e in entries) {
		if (!match(e, /^[0-9]+$/)) continue;
		let comm = readTrim('/proc/' + e + '/comm');
		if (comm != '') active[comm] = true;
	}
	return active;
}

function pidFileAlive(path) {
	let raw = replace(readTrim(path), /[^0-9]/g, '');
	if (raw == '') return false;
	let st = fs.stat('/proc/' + raw);
	if (!st) return false;
	let statTxt = readText('/proc/' + raw + '/stat');
	let parts = split(statTxt, ' ');
	if (length(parts) >= 3 && parts[2] == 'Z') return false;
	return true;
}

function uciListToStr(v) {
	if (type(v) == 'array') return join(' ', v);
	if (v == null) return '';
	return '' + v;
}

function getLanIf(cur) {
	let dev = cur.get('network', 'lan', 'device');
	if (dev && fs.stat('/sys/class/net/' + dev)) return '' + dev;
	return 'br-lan';
}

function getWanIf(cur) {
	let dev = cur.get('network', 'wan', 'device');
	if (dev && fs.stat('/sys/class/net/' + dev)) return '' + dev;
	let rt = runCmd('ip route show default 2>/dev/null');
	let m = match(rt, /[ \t]dev[ \t]+([^ \t\r\n]+)/);
	if (m && m[1]) return m[1];
	return 'wan';
}

function getAwgIf() {
	let lg = loadKvFile(getenv('LEAKGUARD_CONF') || '/etc/leakguard.conf');
	return (lg.AWG_IF && lg.AWG_IF != '') ? lg.AWG_IF : (getenv('AWG_IF') || 'awgtest');
}

function dnsHijackActive() {
	let c1 = runCmd('nft list chain inet fw4 dstnat_lan 2>/dev/null');
	if (index(c1, 'OCLink-LAN-DNS-Redirect') >= 0 || match(c1, /dport 53.*redirect/)) return true;
	let c2 = runCmd('nft list chain inet fw4 dstnat 2>/dev/null');
	if (index(c2, 'OCLink-LAN-DNS-Redirect') >= 0 || match(c2, /dport 53.*redirect/)) return true;
	let c3 = runCmd('nft list table inet dnsmasq 2>/dev/null');
	if (index(c3, 'DNSMASQ HIJACK') >= 0 || match(c3, /dport 53.*redirect/)) return true;
	return false;
}

function parseAllIpAddrs() {
	let v4 = {}, v6 = {};
	let out = runCmd('ip -o addr show 2>/dev/null');
	for (let line in split(out, '\n')) {
		let m4 = match(line, /^[0-9]+:[ \t]+([^ \t@:]+)(@[^ \t:]+)?[ \t]+inet[ \t]+([^ \t]+)/);
		if (m4 && !v4[m4[1]]) v4[m4[1]] = m4[3];
		let m6 = match(line, /^[0-9]+:[ \t]+([^ \t@:]+)(@[^ \t:]+)?[ \t]+inet6[ \t]+([^ \t]+)[ \t]+scope[ \t]+global/);
		if (m6 && !v6[m6[1]]) v6[m6[1]] = m6[3];
	}
	return { v4, v6 };
}

function ocSecret(cur) {
	let sec = cur.get('openclash', 'config', 'dashboard_password');
	if (sec && sec != '') return trim('' + sec);
	let cfg = cur.get('openclash', 'config', 'config_path');
	if (!cfg || !fs.stat(cfg)) {
		let dir = fs.lsdir('/etc/openclash/config');
		if (dir) {
			for (let f in sort(dir)) {
				if (match(f, /\.yaml$/)) { cfg = '/etc/openclash/config/' + f; break; }
			}
		}
	}
	if (!cfg || !fs.stat(cfg)) return '';
	for (let line in split(readText(cfg), '\n')) {
		let m = match(line, /^secret:[ \t]*['"]?([^ \t'"\r]+)['"]?/);
		if (m) return m[1];
	}
	return '';
}

function clashGroupNow(sec, group) {
	let api = getenv('CLASH_API') || 'http://127.0.0.1:9090';
	let hdr = sec != '' ? sprintf('-H "Authorization: Bearer %s" ', replace(sec, /"/g, '')) : '';
	let raw = runCmd(sprintf('curl -s --connect-timeout 1 -m 2 %s"%s/proxies/%s" 2>/dev/null', hdr, api, group));
	if (raw == '') return '';
	let obj = null;
	try { obj = json(raw); } catch (e) {}
	return (obj && type(obj.now) == 'string') ? obj.now : '';
}

function handleModeGet() {
	let cur = uci.cursor();
	let awgIf = getAwgIf();
	let pids = listPidsByComm();
	let awgLinkUp = !!fs.stat('/sys/class/net/' + awgIf);
	let ocUp = !!(pids['clash'] || pids['clash_meta']);
	let tunUp = !!fs.stat('/sys/class/net/utun');
	let lgUp = pidFileAlive('/tmp/leakguard/pid');
	let directFlag = !!fs.stat('/tmp/oc-direct.active');

	let awgUp = false;
	if (awgLinkUp) {
		let rules = runCmd('ip rule 2>/dev/null');
		if (index(rules, 'lookup 200') >= 0) awgUp = true;
	}

	let mainSel = '', vpsSel = '', airportSel = '';
	if (ocUp) {
		let sec = ocSecret(cur);
		mainSel = clashGroupNow(sec, 'Main-Select');
		vpsSel = clashGroupNow(sec, 'VPS-Select');
		airportSel = clashGroupNow(sec, 'Airport-Select');
	}

	let mode = 'direct';
	if (directFlag) {
		mode = 'direct';
	} else if (awgUp) {
		mode = 'awg';
	} else if (ocUp) {
		mode = match(lc(mainSel), /airport/) ? 'airport' : 'hy2';
	}

	let endpoint = '';
	let hsAge = -1;
	if (awgLinkUp) {
		let dump = runCmd('awg show ' + awgIf + ' dump 2>/dev/null');
		let lines = split(trim(dump), '\n');
		if (length(lines) >= 2) {
			let cols = split(lines[1], '\t');
			if (length(cols) >= 5) {
				if (cols[2] && cols[2] != '(none)') endpoint = cols[2];
				let ts = parseIntDef(cols[4], 0);
				if (ts > 0) hsAge = time() - ts;
			}
		}
	}

	let meta = loadKvFile(getenv('AWG_META') || '/etc/awg/active.meta');
	let awgName = (meta.NAME && meta.NAME != '') ? meta.NAME : 'default-vps';

	let awgConf = getenv('AWG_CONF') || '/etc/awg/awgtest.conf';
	let transConfPath = replace(awgConf, /\/[^\/]+$/, '') + '/transport.conf';
	let tconf = loadKvFile(transConfPath);
	let awgTrans = (tconf.TRANSPORT == 'fec' || tconf.TRANSPORT == 'fec_faketcp') ? tconf.TRANSPORT : 'direct';
	let fecRun = pidFileAlive(getenv('FEC_PID_FILE') || '/var/run/oc-speederv2.pid');
	let u2rRun = pidFileAlive(getenv('UDP2RAW_PID_FILE') || '/var/run/oc-udp2raw.pid');

	let dmSec = null;
	cur.foreach('dhcp', 'dnsmasq', (s) => { if (!dmSec) dmSec = s; });
	let dnsServers = dmSec ? uciListToStr(dmSec.server) : '';
	let enMode = cur.get('openclash', 'config', 'en_mode') || '';
	let chinaRoute = cur.get('openclash', 'config', 'china_ip_route') || '0';
	let canRollback = !!fs.stat((getenv('OC_MODE_STATE_DIR') || '/tmp/oc-mode') + '/backup-prev/mode');

	let lgObj = {};
	let lgRaw = readTrim(getenv('LEAKGUARD_STATUS_FILE') || '/tmp/leakguard/status.json');
	if (lgRaw != '') {
		try {
			let parsed = json(lgRaw);
			if (type(parsed) == 'object') lgObj = parsed;
		} catch (e) {}
	}

	return {
		ok: true,
		companion_version: COMPANION_VERSION,
		mode,
		awg_up: awgLinkUp,
		awg_profile: awgName,
		awg_endpoint: endpoint,
		awg_handshake_age: hsAge,
		awg_transport: awgTrans,
		awg_fec_running: fecRun,
		awg_udp2raw_running: u2rRun,
		openclash_up: ocUp,
		leakguard_up: lgUp,
		tun_up: tunUp,
		en_mode: '' + enMode,
		main_select: mainSel,
		vps_select: vpsSel,
		airport_select: airportSel,
		dns_servers: dnsServers,
		dns_hijack_active: dnsHijackActive(),
		china_ip_route: '' + chinaRoute,
		can_rollback: canRollback,
		leakguard: lgObj
	};
}

function handleOverview() {
	let cur = uci.cursor();
	let hostname = readTrim('/proc/sys/kernel/hostname') || 'OpenWrt';
	let model = '', version = '', kernel = '';
	let ub = ubus.connect();
	if (ub) {
		let bd = ub.call('system', 'board');
		if (bd) {
			model = bd.model || '';
			version = (bd.release && bd.release.description) ? bd.release.description : '';
			kernel = bd.kernel || '';
		}
		ub.disconnect();
	}
	if (model == '') model = readTrim('/tmp/sysinfo/model') || 'OpenWrt Router';
	if (version == '') {
		let m = match(readText('/etc/openwrt_release'), /DISTRIB_DESCRIPTION='([^']*)'/);
		if (m) version = m[1];
	}
	if (kernel == '') kernel = trim(runCmd('uname -r 2>/dev/null')) || 'unknown';

	let upParts = split(readTrim('/proc/uptime'), ' ');
	let uptimeSec = int(+(upParts[0] || 0));
	let la = split(readTrim('/proc/loadavg'), ' ');
	let loadArr = [la[0] || '0', la[1] || '0', la[2] || '0'];

	let memTotal = 0, memFree = 0, memAvail = 0, memBuf = 0, memCache = 0;
	for (let line in split(readText('/proc/meminfo'), '\n')) {
		let m = match(line, /^([A-Za-z]+):[ \t]+([0-9]+)/);
		if (!m) continue;
		let v = int(m[2]);
		if (m[1] == 'MemTotal') memTotal = v;
		else if (m[1] == 'MemFree') memFree = v;
		else if (m[1] == 'MemAvailable') memAvail = v;
		else if (m[1] == 'Buffers') memBuf = v;
		else if (m[1] == 'Cached') memCache = v;
	}

	let tempMc = parseIntDef(readTrim('/sys/class/thermal/thermal_zone0/temp'), 0);
	let cpuCores = 0;
	for (let line in split(readText('/proc/cpuinfo'), '\n')) {
		if (match(line, /^processor[ \t]*:/)) cpuCores++;
	}
	if (cpuCores < 1) cpuCores = 1;

	let lanIf = getLanIf(cur);
	let wanIf = getWanIf(cur);
	let addrs = parseAllIpAddrs();
	let lanIp = addrs.v4[lanIf] || '';
	let wanIp = addrs.v4[wanIf] || '';

	let clientCnt = 0;
	for (let line in split(readText('/tmp/dhcp.leases'), '\n')) {
		if (trim(line) != '') clientCnt++;
	}

	let mounts = [];
	let dfLines = split(readText('/proc/mounts') != '' ? runCmd('df -P -k 2>/dev/null') : '', '\n');
	for (let i = 1; i < length(dfLines); i++) {
		let line = trim(dfLines[i]);
		if (line == '') continue;
		let cols = split(line, /[ \t]+/);
		if (length(cols) < 6) continue;
		let mp = cols[5];
		if (mp == '/' || mp == '/overlay' || substr(mp, 0, 5) == '/mnt/') {
			push(mounts, {
				mount: mp,
				fs: cols[0],
				total_kb: parseIntDef(cols[1], 0),
				used_kb: parseIntDef(cols[2], 0),
				avail_kb: parseIntDef(cols[3], 0),
				use_pct: parseIntDef(replace(cols[4], /%/g, ''), 0)
			});
		}
	}

	// CPU calculation with >= 600 total jiffies (~3s on dual-core) smoothing window
	let statLine = split(readText('/proc/stat'), '\n')[0] || '';
	let sc = split(trim(statLine), /[ \t]+/);
	let curUsed = parseIntDef(sc[1], 0) + parseIntDef(sc[2], 0) + parseIntDef(sc[3], 0) + parseIntDef(sc[6], 0) + parseIntDef(sc[7], 0);
	let curTot = curUsed + parseIntDef(sc[4], 0) + parseIntDef(sc[5], 0);
	let prevStr = readTrim('/tmp/oc-cpu.prev');
	let prevParts = prevStr != '' ? split(prevStr, ' ') : [curUsed, curTot];
	let prevUsed = parseIntDef(prevParts[0], curUsed);
	let prevTot = parseIntDef(prevParts[1], curTot);
	let dt = curTot - prevTot;
	let cpuPct = 0;
	if (dt >= 600 || !fs.stat('/tmp/oc-cpu.last')) {
		fs.writefile('/tmp/oc-cpu.prev', sprintf('%d %d\n', curUsed, curTot));
		let du = curUsed - prevUsed;
		cpuPct = (dt > 0 && du >= 0) ? int((du * 100) / dt) : 0;
		fs.writefile('/tmp/oc-cpu.last', sprintf('%d\n', cpuPct));
	} else {
		cpuPct = parseIntDef(readTrim('/tmp/oc-cpu.last'), 0);
	}

	return {
		ok: true,
		hostname,
		model,
		version,
		kernel,
		uptime_sec: uptimeSec,
		load: loadArr,
		cpu_cores: cpuCores,
		cpu_pct: cpuPct,
		temp_c: +(sprintf('%.1f', tempMc / 1000.0)),
		mem_total_kb: memTotal,
		mem_free_kb: memFree,
		mem_avail_kb: memAvail,
		mem_buffers_kb: memBuf,
		mem_cached_kb: memCache,
		lan_ip: lanIp,
		wan_ip: wanIp,
		client_count: clientCnt,
		mounts
	};
}

function handleInterfaces() {
	let addrs = parseAllIpAddrs();
	let skip = { sit0: true, ip6tnl0: true, gre0: true, gretap0: true, erspan0: true };
	let dirs = fs.lsdir('/sys/class/net') || [];
	let out = [];
	for (let dev in sort(dirs)) {
		if (skip[dev]) continue;
		let base = '/sys/class/net/' + dev;
		push(out, {
			name: dev,
			state: readTrim(base + '/operstate') || 'unknown',
			mtu: parseIntDef(readTrim(base + '/mtu'), 0),
			mac: readTrim(base + '/address'),
			ipv4: addrs.v4[dev] || '',
			ipv6: addrs.v6[dev] || '',
			rx_bytes: parseIntDef(readTrim(base + '/statistics/rx_bytes'), 0),
			tx_bytes: parseIntDef(readTrim(base + '/statistics/tx_bytes'), 0),
			rx_packets: parseIntDef(readTrim(base + '/statistics/rx_packets'), 0),
			tx_packets: parseIntDef(readTrim(base + '/statistics/tx_packets'), 0)
		});
	}
	return { ok: true, interfaces: out };
}

function parseIwDevMap() {
	let out = runCmd('iw dev 2>/dev/null');
	let ifaces = [];
	let curIf = null;
	for (let line in split(out, '\n')) {
		let mi = match(line, /^[ \t]*Interface[ \t]+([^ \t]+)/);
		if (mi) {
			curIf = { iface: mi[1], ssid: '', freq: 0 };
			push(ifaces, curIf);
			continue;
		}
		if (!curIf) continue;
		let ms = match(line, /^[ \t]*ssid[ \t]+(.+)$/);
		if (ms) curIf.ssid = trim(ms[1]);
		let mf = match(line, /^[ \t]*channel[ \t]+[0-9]+[ \t]+\(([0-9]+)[ \t]*MHz/);
		if (mf) curIf.freq = int(mf[1]);
	}
	return ifaces;
}

function handleClients() {
	let neighMap = {};
	for (let line in split(runCmd('ip neigh show 2>/dev/null'), '\n')) {
		let cols = split(trim(line), /[ \t]+/);
		if (length(cols) >= 2) neighMap[cols[0]] = cols[length(cols) - 1];
	}

	let staMap = {};
	for (let info in parseIwDevMap()) {
		let band = info.freq >= 5000 ? '5G' : (info.freq >= 2400 ? '2.4G' : info.iface);
		let dump = runCmd('iw dev ' + info.iface + ' station dump 2>/dev/null');
		let mac = '', sig = 0, rx = '', tx = '';
		let flush = () => {
			if (mac != '') staMap[mac] = { band, sig, rx, tx };
		};
		for (let line in split(dump, '\n')) {
			let ms = match(line, /^Station[ \t]+([0-9a-fA-F:]+)/);
			if (ms) {
				flush();
				mac = lc(ms[1]); sig = 0; rx = ''; tx = '';
				continue;
			}
			let mg = match(line, /signal avg:[ \t]*(-?[0-9]+)/);
			if (mg) sig = int(mg[1]);
			let mr = match(line, /rx bitrate:[ \t]*([^ \t]+[ \t]+[^ \t]+)/);
			if (mr) rx = mr[1];
			let mt = match(line, /tx bitrate:[ \t]*([^ \t]+[ \t]+[^ \t]+)/);
			if (mt) tx = mt[1];
		}
		flush();
	}

	let clients = [];
	for (let line in split(readText('/tmp/dhcp.leases'), '\n')) {
		let cols = split(trim(line), /[ \t]+/);
		if (length(cols) < 4) continue;
		let exp = parseIntDef(cols[0], 0);
		let mac = cols[1], ip = cols[2], host = cols[3];
		let sta = staMap[lc(mac)];
		push(clients, {
			ip,
			mac,
			host,
			expires: exp,
			state: neighMap[ip] || '',
			wifi_band: sta ? sta.band : '',
			signal_dbm: sta ? sta.sig : 0,
			rx_rate: sta ? sta.rx : '',
			tx_rate: sta ? sta.tx : ''
		});
	}
	return { ok: true, clients };
}

function handleWifi() {
	let cur = uci.cursor();
	let iwMap = parseIwDevMap();
	let ssidToIf = {};
	for (let info in iwMap) {
		if (info.ssid != '' && !ssidToIf[info.ssid]) ssidToIf[info.ssid] = info.iface;
	}
	let radios = [];
	cur.foreach('wireless', 'wifi-iface', (s) => {
		let dev = s.device;
		if (!dev) return;
		let sec = s['.name'];
		let band = cur.get('wireless', dev, 'band') || '';
		let chan = cur.get('wireless', dev, 'channel') || '';
		let ssid = s.ssid || '';
		let enc = s.encryption || '';
		let disabled = parseBool(s.disabled, false);
		let apIf = s.ifname || (ssid != '' ? ssidToIf[ssid] : '') || ('phy' + replace(dev, /^radio/, '') + '-ap0');
		let staCnt = 0;
		for (let line in split(runCmd('iw dev ' + apIf + ' station dump 2>/dev/null'), '\n')) {
			if (substr(line, 0, 8) == 'Station ') staCnt++;
		}
		push(radios, {
			section: sec,
			device: '' + dev,
			band: '' + band,
			channel: '' + chan,
			ssid: '' + ssid,
			encryption: '' + enc,
			enabled: !disabled,
			clients: staCnt,
			password_masked: '********'
		});
	});
	return { ok: true, radios };
}

function handleDns() {
	let cur = uci.cursor();
	let dm = null;
	cur.foreach('dhcp', 'dnsmasq', (s) => { if (!dm) dm = s; });
	return {
		ok: true,
		servers: dm ? uciListToStr(dm.server) : '',
		noresolv: dm ? parseBool(dm.noresolv, false) : false,
		uci_dns_redirect: dm ? parseBool(dm.dns_redirect, false) : false,
		fw_dns_hijack: dnsHijackActive(),
		filter_aaaa: dm ? parseBool(dm.filter_aaaa, false) : false,
		cachesize: dm ? parseIntDef(dm.cachesize, 0) : 0
	};
}

function handleRouting() {
	return {
		ok: true,
		rules: runCmd('ip rule 2>/dev/null'),
		main: runCmd('ip route show table main 2>/dev/null'),
		table200: runCmd('ip route show table 200 2>/dev/null')
	};
}

function handleFirewall() {
	let allFw = runCmd('uci show firewall 2>/dev/null');
	let defs = [], zones = [], rules = [];
	for (let line in split(allFw, '\n')) {
		if (match(line, /^firewall\.@defaults\[0\]/)) push(defs, line);
		if (match(line, /firewall\.(@zone|awg)[^=]*\.(name|network|device|input|output|forward|masq|mtu_fix)=/)) push(zones, line);
		if (match(line, /firewall\.(@rule|@redirect|oclink)[^=]*\.(name|src|dest|proto|dest_port|src_dport|target)=/)) push(rules, line);
	}
	return {
		ok: true,
		defaults: join('\n', defs),
		zones: join('\n', zones),
		rules: join('\n', rules),
		nft_tables: runCmd('nft list tables 2>/dev/null')
	};
}

function handleServices() {
	let cur = uci.cursor();
	let awgIf = getAwgIf();
	let lanIf = getLanIf(cur);
	let pids = listPidsByComm();
	let rcEntries = fs.lsdir('/etc/rc.d') || [];
	let enabledMap = {};
	for (let f in rcEntries) {
		let m = match(f, /^S[0-9][0-9](.+)$/);
		if (m) enabledMap[m[1]] = true;
	}
	let nftTables = runCmd('nft list tables 2>/dev/null');
	let mountsTxt = readText('/proc/mounts');
	let lgAlive = pidFileAlive('/tmp/leakguard/pid');

	let controllable = { 'awg-router': true, openclash: true, leakguard: true, dnsmasq: true, firewall: true };
	let list = ['awg-router', 'openclash', 'leakguard', 'dnsmasq', 'firewall', 'uhttpd', 'dropbear', 'network', 'fstab'];
	let services = [];
	for (let svc in list) {
		let st = fs.stat('/etc/init.d/' + svc);
		if (!st) continue;
		let running = false;
		if (svc == 'awg-router') running = !!fs.stat('/sys/class/net/' + awgIf);
		else if (svc == 'openclash') running = !!(pids['clash'] || pids['clash_meta']);
		else if (svc == 'leakguard') running = lgAlive;
		else if (svc == 'dnsmasq') running = !!pids['dnsmasq'];
		else if (svc == 'uhttpd') running = !!pids['uhttpd'];
		else if (svc == 'dropbear') running = !!pids['dropbear'];
		else if (svc == 'firewall') running = (index(nftTables, 'inet fw4') >= 0);
		else if (svc == 'network') running = !!fs.stat('/sys/class/net/' + lanIf);
		else if (svc == 'fstab') running = (index(mountsTxt, '/mnt/') >= 0);
		push(services, {
			name: svc,
			enabled: !!enabledMap[svc],
			running,
			controllable: !!controllable[svc]
		});
	}
	return { ok: true, services };
}

function handleBackups() {
	let bdir = getenv('OC_BACKUP_DIR');
	if (!bdir || bdir == '') bdir = fs.stat('/mnt/data') ? '/mnt/data/backups' : '/etc/oclink-backups';
	let items = [];
	let entries = fs.lsdir(bdir);
	if (entries) {
		for (let f in sort(entries)) {
			if (!match(f, /\.tgz$/)) continue;
			let st = fs.stat(bdir + '/' + f);
			if (!st || st.type != 'file') continue;
			push(items, { name: f, size: st.size, mtime: fmtDate(st.mtime) });
		}
	}
	return { ok: true, dir: bdir, backups: items };
}

function handleKernelGet() {
	let cur = uci.cursor();
	let awgIf = getAwgIf();

	// 1. Firewall defaults
	let fwDef = null;
	cur.foreach('firewall', 'defaults', (s) => { if (!fwDef) fwDef = s; });
	let firewall = {
		flow_offloading: fwDef ? parseBool(fwDef.flow_offloading, false) : false,
		flow_offloading_hw: fwDef ? parseBool(fwDef.flow_offloading_hw, false) : false,
		fullcone: fwDef ? parseBool(fwDef.fullcone, false) : false,
		syn_flood: fwDef ? parseBool(fwDef.syn_flood, true) : true,
		dns_hijack: dnsHijackActive()
	};

	// 2. Sysctl
	let tcpCc = readTrim('/proc/sys/net/ipv4/tcp_congestion_control') || 'cubic';
	let tcpAvailRaw = readTrim('/proc/sys/net/ipv4/tcp_available_congestion_control') || tcpCc;
	let tcpAvail = [];
	for (let a in split(tcpAvailRaw, /[ \t]+/)) if (a != '') push(tcpAvail, a);
	let sysctl = {
		tcp_cc: tcpCc,
		tcp_cc_available: tcpAvail,
		default_qdisc: readTrim('/proc/sys/net/core/default_qdisc') || 'fq_codel',
		conntrack_max: parseIntDef(readTrim('/proc/sys/net/netfilter/nf_conntrack_max'), 0),
		conntrack_count: parseIntDef(readTrim('/proc/sys/net/netfilter/nf_conntrack_count'), 0),
		ip_forward: parseBool(readTrim('/proc/sys/net/ipv4/ip_forward'), true)
	};

	// 3. Kernel AWG (never returns PrivateKey)
	let awgMod = (index('\n' + readText('/proc/modules'), '\namneziawg ') >= 0);
	let awgUp = !!fs.stat('/sys/class/net/' + awgIf);
	let awgMtu = 0, awgPort = 0, awgHsAge = -1;
	if (awgUp) {
		awgMtu = parseIntDef(readTrim('/sys/class/net/' + awgIf + '/mtu'), 1280);
		let dump = runCmd('awg show ' + awgIf + ' dump 2>/dev/null');
		let lines = split(trim(dump), '\n');
		if (length(lines) >= 1) {
			let hdr = split(lines[0], '\t');
			if (length(hdr) >= 3) awgPort = parseIntDef(hdr[2], 0);
		}
		if (length(lines) >= 2) {
			let peer = split(lines[1], '\t');
			let ts = length(peer) >= 5 ? parseIntDef(peer[4], 0) : 0;
			if (ts > 0) awgHsAge = time() - ts;
		}
	}
	let confMap = loadKvFile('/etc/awg/' + awgIf + '.conf');
	if (awgMtu == 0) {
		let meta = loadKvFile('/etc/awg/active.meta');
		awgMtu = parseIntDef(meta.MTU, 1280);
	}
	let kernel_awg = {
		module_loaded: awgMod,
		iface: awgIf,
		active: awgUp,
		mtu: awgMtu > 0 ? awgMtu : 1280,
		listen_port: awgPort,
		handshake_age: awgHsAge,
		jc: parseIntDef(confMap.Jc, 0),
		jmin: parseIntDef(confMap.Jmin, 0),
		jmax: parseIntDef(confMap.Jmax, 0),
		s1: parseIntDef(confMap.S1, 0),
		s2: parseIntDef(confMap.S2, 0),
		s3: parseIntDef(confMap.S3, 0),
		s4: parseIntDef(confMap.S4, 0),
		h1: confMap.H1 || '',
		h2: confMap.H2 || '',
		h3: confMap.H3 || '',
		h4: confMap.H4 || '',
		keepalive: parseIntDef(confMap.PersistentKeepalive, 0)
	};

	// 4. OpenClash / Mihomo core (cache `clash -v` by binary mtime+size to avoid spawning 30MB Go binary every open)
	let ocBin = '';
	for (let b in ['/etc/openclash/clash', '/etc/openclash/core/clash_meta']) {
		let st = fs.stat(b);
		if (st && st.type == 'file') { ocBin = b; break; }
	}
	let ocVer = '';
	if (ocBin != '') {
		let bst = fs.stat(ocBin);
		let sig = sprintf('%s:%d:%d', ocBin, bst.mtime, bst.size);
		let cache = split(readTrim('/tmp/oc-clash-ver.cache'), '\n');
		if (length(cache) >= 2 && cache[0] == sig) {
			ocVer = cache[1];
		} else {
			ocVer = trim(split(runCmd(ocBin + ' -v 2>/dev/null'), '\n')[0] || '');
			fs.writefile('/tmp/oc-clash-ver.cache', sig + '\n' + ocVer + '\n');
		}
	}
	let oc = cur.get_all('openclash', 'config') || {};
	let geoFiles = [];
	for (let gf in ['/etc/openclash/Country.mmdb', '/etc/openclash/GeoSite.dat', '/etc/openclash/GeoIP.dat', '/etc/openclash/ASN.mmdb']) {
		let st = fs.stat(gf);
		if (st && st.type == 'file') {
			push(geoFiles, { name: replace(gf, /^.*\//, ''), size: st.size, mtime: fmtDate(st.mtime) });
		}
	}
	let openclash_core = {
		core_version_str: ocVer,
		core_arch: '' + (oc.core_version || trim(runCmd('uname -m 2>/dev/null'))),
		config_path: '' + (oc.config_path || ''),
		en_mode: '' + (oc.en_mode || 'fake-ip'),
		stack_type: '' + (oc.stack_type || 'gvisor'),
		china_ip_route: parseBool(oc.china_ip_route, false),
		enable_udp_proxy: parseBool(oc.enable_udp_proxy, true),
		ipv6_enable: parseBool(oc.ipv6_enable, false),
		ipv6_dns: parseBool(oc.ipv6_dns, false),
		enable_redirect_dns: parseBool(oc.enable_redirect_dns, true),
		filter_aaaa_dns: parseBool(oc.filter_aaaa_dns, false),
		common_ports: parseBool(oc.common_ports, false),
		ports: {
			cn: parseIntDef(oc.cn_port, 9090),
			http: parseIntDef(oc.http_port, 7890),
			socks: parseIntDef(oc.socks_port, 7891),
			mixed: parseIntDef(oc.mixed_port, 7893),
			dns: parseIntDef(oc.dns_port, 7874),
			tproxy: parseIntDef(oc.tproxy_port, 7895)
		},
		geo_files: geoFiles
	};

	// 5. Dnsmasq
	let dm = null;
	cur.foreach('dhcp', 'dnsmasq', (s) => { if (!dm) dm = s; });
	let dnsmasq = {
		filter_aaaa: dm ? parseBool(dm.filter_aaaa, false) : false,
		rebind_protection: dm ? parseBool(dm.rebind_protection, true) : true,
		noresolv: dm ? parseBool(dm.noresolv, false) : false,
		dns_redirect: dm ? parseBool(dm.dns_redirect, false) : false,
		cachesize: dm ? parseIntDef(dm.cachesize, 0) : 0,
		min_cache_ttl: dm ? parseIntDef(dm.min_cache_ttl, 0) : 0,
		ednspacket_max: dm ? parseIntDef(dm.ednspacket_max, 1232) : 1232,
		servers: dm ? uciListToStr(dm.server) : ''
	};

	return { ok: true, firewall, sysctl, kernel_awg, openclash_core, dnsmasq };
}

function handleLgGet() {
	let readLines = (path) => {
		let arr = [];
		for (let l in split(readText(path), '\n')) {
			l = trim(l);
			if (l != '' && substr(l, 0, 1) != '#') push(arr, l);
		}
		return arr;
	};
	let leases = [];
	for (let l in split(readText('/tmp/dhcp.leases'), '\n')) {
		let c = split(trim(l), /[ \t]+/);
		if (length(c) >= 4) push(leases, { ip: c[2], mac: c[1], host: c[3] });
	}
	return {
		ok: true,
		allow_ips: readLines('/etc/leakguard/allow_ips'),
		block_ips: readLines('/etc/leakguard/block_ips'),
		leases
	};
}

function handleConfigList() {
	let cur = uci.cursor();
	let activePath = '' + (cur.get('openclash', 'config', 'config_path') || '');
	let cfgDir = '/etc/openclash/config';
	let configs = [];
	let entries = fs.lsdir(cfgDir);
	if (entries) {
		for (let f in sort(entries)) {
			if (!match(f, /\.yaml$/)) continue;
			let full = cfgDir + '/' + f;
			let st = fs.stat(full);
			if (!st || st.type != 'file') continue;
			push(configs, {
				name: replace(f, /\.yaml$/, ''),
				size: st.size,
				mtime: fmtDate(st.mtime),
				active: (full == activePath)
			});
		}
	}
	return {
		ok: true,
		active: replace(activePath, /^.*\//, ''),
		configs
	};
}

const cmd = ARGV[0] || '';
let res = null;
if (cmd == 'mode_get') res = handleModeGet();
else if (cmd == 'router_overview') res = handleOverview();
else if (cmd == 'router_interfaces') res = handleInterfaces();
else if (cmd == 'router_clients') res = handleClients();
else if (cmd == 'router_wifi') res = handleWifi();
else if (cmd == 'router_dns') res = handleDns();
else if (cmd == 'router_routing') res = handleRouting();
else if (cmd == 'router_firewall') res = handleFirewall();
else if (cmd == 'router_services') res = handleServices();
else if (cmd == 'router_backups') res = handleBackups();
else if (cmd == 'router_kernel_get') res = handleKernelGet();
else if (cmd == 'lg_get') res = handleLgGet();
else if (cmd == 'config_list') res = handleConfigList();
else exit(2);

printf('%J\n', res);
