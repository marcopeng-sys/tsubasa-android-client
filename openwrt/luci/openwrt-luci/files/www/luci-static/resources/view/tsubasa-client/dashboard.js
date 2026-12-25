'use strict';
'require view';
'require rpc';
'require poll';
'require ui';

var object = 'tsubasa.client';
var isZh = typeof navigator !== 'undefined' && /^zh/i.test(navigator.language || '');
function tr(en,zh){ return isZh ? zh : en; }
var getSettings = rpc.declare({ object: object, method: 'settings', expect: { '': {} } });
var getPaths = rpc.declare({ object: object, method: 'path_status', expect: { '': {} } });
var getStatus = rpc.declare({ object: object, method: 'status', expect: { '': {} } });
var saveSettings = rpc.declare({ object: object, method: 'save_settings',
  params: ['enabled', 'server', 'port', 'inner', 'dns', 'socks_port', 'paths', 'udp_streams'], expect: { '': {} } });
var savePsk = rpc.declare({ object: object, method: 'set_psk', params: ['psk'], expect: { '': {} } });
var start = rpc.declare({ object: object, method: 'start', expect: { '': {} } });
var apply = rpc.declare({ object: object, method: 'apply', expect: { '': {} } });
var stop = rpc.declare({ object: object, method: 'stop', expect: { '': {} } });


/* Canonical YAML Tools subset. No executable YAML tags, remote includes,
 * aliases, flow objects or hidden conversion. Only validated Tsubasa rows are used. */
function parsePeerYaml(text) {
  if (typeof text !== 'string' || text.length > 262144 || /[\u0000\t]/.test(text)) throw new Error('Invalid or oversized YAML');
  var rows = [], row = null, inList = false, seenList = false, indent = -1, fieldIndent = -1, invalid = false;
  function scalar(v) {
    v = v.trim();
    if (!v || /^(?:[&*!]|\{|\[|\||>)/.test(v)) throw new Error('Unsupported YAML syntax');
    if (v[0] === '"') { var x = JSON.parse(v); if (typeof x !== 'string') throw new Error('String required'); return x; }
    if (v[0] === "'") { if (v[v.length-1] !== "'") throw new Error('Bad quoted scalar'); return v.slice(1,-1).replace(/''/g,"'"); }
    if (/^[^#\r\n]+$/.test(v)) return v.replace(/\s+#.*$/, '').trim();
    throw new Error('Unsupported scalar');
  }
  function put(k, v) { if (Object.prototype.hasOwnProperty.call(row,k)) { invalid = true; return; } row[k] = v; }
  function finish() {
    if (!row) return;
    if (row.type && scalar(row.type) === 'tsubasa') {
      if (invalid) throw new Error('Duplicate or nested Tsubasa fields');
      var allowed = ['name','type','server','port','password','inner','dns','udp-streams','paths'];
      if (Object.keys(row).some(function(k){return allowed.indexOf(k)<0;})) throw new Error('Unsupported Tsubasa field');
      var x = {}; allowed.forEach(function(k){ if (row[k] != null) x[k] = scalar(row[k]); });
      function ip(a){return typeof a==='string' && /^(0|[1-9]\d{0,2})(\.(0|[1-9]\d{0,2})){3}$/.test(a) && a.split('.').every(function(n){return Number(n)<=255;});}
      function integer(v,lo,hi) {return /^\d{1,5}$/.test(v||'') && Number(v)>=lo && Number(v)<=hi;}
      var m=(x.inner||'').match(/^([^/]+)\/(\d{1,2})$/);
      if (!x.name || x.name.length>80 || !ip(x.server) || !integer(x.port,1,65535) || !m || !ip(m[1]) || !integer(m[2],1,32) || !ip(x.dns) || !/^[a-fA-F0-9]{64}$/.test(x.password||'') || (x['udp-streams']!==undefined && !/^(true|false)$/.test(x['udp-streams'])) || (x.paths!==undefined&&!integer(x.paths,1,4))) throw new Error('Profile requires authorized IPv4, CIDR, port, DNS and a 64-hex PSK');
      if (rows.length>=32) throw new Error('Too many profiles');
      rows.push(x);
    }
    row=null;invalid=false;
  }
  text.replace(/^\uFEFF/,'').split(/\r?\n/).forEach(function(line){
    if (!line.trim() || /^\s*#/.test(line) || /^---\s*$/.test(line)) return;
    if (!inList) { if (/^proxies:\s*(?:#.*)?$/.test(line)) {if(seenList)throw new Error('Multiple proxies lists');seenList=true;inList=true;} return; }
    var top=line.match(/^([ ]*)-\s+([a-zA-Z0-9_-]+):\s*(.*?)\s*$/);
    if (top && (indent<0 || top[1].length===indent)) { finish(); indent=top[1].length; fieldIndent=indent+2; row=Object.create(null); put(top[2],top[3]);return; }
    if (row) {
      if (/^[^ ]/.test(line)) {finish();inList=false;return;}
      var m=line.match(/^([ ]+)([A-Za-z0-9_-]+):\s*(.*?)\s*$/);
      if (m && m[1].length===fieldIndent) {put(m[2],m[3]);return;}
      invalid=true;
    }
  }); finish();
  if(!rows.length) throw new Error('No supported Tsubasa profile found');
  var names=Object.create(null);rows.forEach(function(r){if(names[r.name])throw new Error('Duplicate Tsubasa profile name');names[r.name]=true;});
  return rows;
}
function metric(v, max) {return typeof v==='number' && Number.isFinite(v) && v>=0 && v<=max ? v:null;}
function fmtLoss(v){v=metric(v,1);return v===null?'—':(v*100).toFixed(1)+'%';}
function fmtRTT(v){v=metric(v,600000);return v===null||v===0?'—':v.toFixed(0)+' ms';}
function fmtPackets(v){v=metric(v,Number.MAX_SAFE_INTEGER);return v===null?'—':v.toLocaleString();}

return view.extend({
  load: function() { return Promise.all([getSettings(), getStatus(), getPaths().catch(function(){return null;})]); },
  render: function(data) {
    var cfg = data[0] || {}, nodes = {}, buttons = [], busy = false;
    var svc = E('strong', {'id': 'tsb-state'}, 'Unavailable');
    var cred = E('strong', {'id': 'tsb-credential'}, 'Unknown');
    var message = E('p', {'id': 'tsb-message', 'aria-live': 'polite'}, '');
    var refresh = function(s) {
      if (!s || s.ok !== true) { svc.textContent = 'Unavailable'; cred.textContent = 'Unknown'; return; }
      svc.textContent = s.state === 'running' ? tr('Local SOCKS service ready','本地 SOCKS 服务已就绪') :
          s.state === 'starting' ? tr('Starting','正在连接') : tr('Stopped','未启动');
      cred.textContent = s.credential_configured === true ? tr('Configured (not displayed)','已配置（隐藏）') : tr('Not configured','未配置');
    };
    refresh(data[1]);
    var metricsInfo=E('p',{'class':'cbi-map-descr'},'Waiting for tunnel data');
    var metricsRows=E('tbody');
    function redrawPaths(result){
      var actual=result&&result.ok===true&&result.source==='native'&&Array.isArray(result.paths)?result.paths:[];
      var count=Math.min(4,Math.max(1,actual.length||Number(cfg.paths)||4));
      metricsRows.textContent='';
      for(var i=0;i<count;i++){
        var row=actual[i],valid=row&&typeof row==='object';
        var state=valid?(row.dead===true?'Lost':(row.active===true?'Active TX':(row.active_in===true?'Active RX':'Standby'))):'Not measured';
        var label=valid&&metric(row.id,4294967295)!==null?'Path '+String(row.id):'Path '+String(i+1);
        var style=state==='Lost'?'color:var(--error-color,#b45309)':state.indexOf('Active')===0?'color:var(--success-color,#16803c)':'';
        metricsRows.appendChild(E('tr',{'class':'tr'},[
          E('td',{'class':'td'},label),E('td',{'class':'td','style':style},state),E('td',{'class':'td'},valid?fmtRTT(row.rtt_ms):'—'),E('td',{'class':'td'},valid?fmtLoss(row.loss):'—'),E('td',{'class':'td'},valid?fmtLoss(row.loss_in):'—'),E('td',{'class':'td'},valid?fmtPackets(row.sent):'—'),E('td',{'class':'td'},valid?fmtPackets(row.received):'—')
        ]));
      }
      metricsInfo.textContent=actual.length?'Live native Yamabiko measurements · min RTT per path · two independent loss estimates':'No path measurements. Start a configured tunnel to obtain data; dashes are not zero.';
    }
    redrawPaths(data[2]);
    function input(name, type, fallback, title) {
      var a = {'id': 'tsb-' + name, 'class': 'cbi-input-text', 'type': type, 'autocomplete': 'off'};
      if (type === 'checkbox') { if (cfg[name] === '1') a.checked = ''; }
      else { a.value = cfg[name] == null || cfg[name] === '' ? fallback : cfg[name]; }
      var n = E('input', a);
      // Set properties explicitly because the checkbox/value are form state, not markup.
      if (type === 'checkbox') n.checked = cfg[name] === '1';
      else n.value = cfg[name] == null || cfg[name] === '' ? fallback : cfg[name];
      nodes[name] = n;
      return E('div', {'class': 'cbi-value'}, [
        E('label', {'class': 'cbi-value-title', 'for': 'tsb-' + name}, title),
        E('div', {'class': 'cbi-value-field'}, [n])
      ]);
    }
    function value(name) { return nodes[name].type === 'checkbox' ? (nodes[name].checked ? '1' : '0') : nodes[name].value.trim(); }
    function show(t, error) { message.textContent = t; message.className = error ? 'alert-message warning' : 'alert-message notice'; }
    function action(fn, success, finallyFn) {
      return function(ev) {
        ev.preventDefault(); if (busy) return;
        busy = true; buttons.forEach(function(b) { b.disabled = true; });
        show('Working…', false);
        return Promise.resolve().then(fn).then(function(r) {
          if (!r || r.ok !== true) { show('Request rejected. Check settings and permissions.', true); }
          else { show(success, false); }
        }).catch(function() { show('Request failed. Check permissions and service availability.', true); })
          .then(function() { if (finallyFn) finallyFn(); return getStatus().then(refresh).catch(function(){ refresh(null); }); })
          .finally(function() { busy = false; buttons.forEach(function(b) { b.disabled = false; }); });
      };
    }
    function button(id, label, fn, success, cls, finallyFn) {
      var b = E('button', {'id': 'tsb-' + id, 'type': 'button', 'class': 'btn cbi-button ' + (cls || ''), 'click': action(fn, success, finallyFn)}, label);
      buttons.push(b); return b;
    }
    var password = E('input', {'id':'tsb-psk', 'type':'password', 'class':'cbi-input-text', 'autocomplete':'new-password', 'maxlength':'64', 'placeholder':'Enter a new 64-hex PSK'});
    var form = [
      input('enabled','checkbox','0',tr('Enable configuration','启用配置')),
      input('server','text','',tr('Server IPv4','服务端 IPv4')),
      input('port','number','15300',tr('Server UDP port','服务端 UDP 端口')),
      input('inner','text','',tr('Assigned inner IPv4 / CIDR','分配的隧道 IPv4 / CIDR')),
      input('dns','text','',tr('Assigned DNS IPv4','隧道 DNS IPv4')),
      input('socks_port','number','1089',tr('Local SOCKS5 port','本地 SOCKS5 端口')),
      input('paths','number','4',tr('Transport paths (1–4)','并行路径（1–4）')),
      input('udp_streams','checkbox','0',tr('Experimental UDP streams','实验性 UDP 流'))
    ];
    var imported=[], importChoice=E('select',{'class':'cbi-input-select','id':'tsb-import-select','disabled':''}), fileInput=E('input',{'type':'file','accept':'.yaml,.yml','id':'tsb-yaml-file'}), pasteBox=E('textarea',{'rows':'5','class':'cbi-input-textarea','placeholder':'Paste local YAML Tools configuration','autocomplete':'off','style':'width:100%;max-width:680px;','id':'tsb-yaml-text'}), importNote=E('p',{'aria-live':'polite','id':'tsb-import-note'},'Local preview only. No network request; no settings saved until you explicitly save.');
    function loadProfiles(text){
      imported=[];importChoice.textContent='';importChoice.disabled=true;
      try{imported=parsePeerYaml(text);imported.forEach(function(x,i){importChoice.appendChild(E('option',{'value':String(i)},x.name));});importChoice.disabled=false;importNote.textContent=String(imported.length)+' compatible Tsubasa profile(s). Choose one and review.';}
      catch(e){importNote.textContent='Import rejected: '+e.message;}
    }
    fileInput.addEventListener('change',function(){var file=fileInput.files&&fileInput.files[0];if(!file)return;if(file.size>262144){importNote.textContent='File exceeds 256 KiB limit';fileInput.value='';return;}file.text().then(loadProfiles).catch(function(){importNote.textContent='Cannot read YAML';});fileInput.value='';});
    var inspectButton=E('button',{'type':'button','class':'btn cbi-button','click':function(ev){ev.preventDefault();loadProfiles(pasteBox.value);pasteBox.value='';}},tr('Preview pasted YAML','预览粘贴的 YAML'));
    var useButton=E('button',{'type':'button','class':'btn cbi-button cbi-button-action','click':function(ev){ev.preventDefault();var x=imported[Number(importChoice.value)];if(!x)return;nodes.server.value=x.server;nodes.port.value=x.port;nodes.inner.value=x.inner;nodes.dns.value=x.dns;nodes.paths.value=x.paths||'4';nodes.udp_streams.checked=x['udp-streams']==='true';nodes.enabled.checked=false;password.value=x.password;imported=[];importChoice.textContent='';importChoice.disabled=true;pasteBox.value='';importNote.textContent='Fields loaded, PSK masked. Save settings and save new PSK, then explicitly enable and start when ready.';}},tr('Load fields for review','加载并检查字段'));
    var save = button('save',tr('Save settings','保存配置'),function() {
      return saveSettings(value('enabled'),value('server'),value('port'),value('inner'),value('dns'),value('socks_port'),value('paths'),value('udp_streams')).then(function(r){if(r&&r.ok===true)cfg.paths=value('paths');return r;});
    },'Settings saved. No service start or restart was requested.','cbi-button-save');
    var set = button('save-psk',tr('Save new PSK','保存新凭证'),function() {
      return savePsk(password.value);
    },'New PSK stored. Existing service was not restarted.','cbi-button-save',function(){password.value='';});
    var startBtn = button('start',tr('Start','启动'),start,'Start requested; check local service status.','cbi-button-action');
    var applyBtn = button('apply',tr('Apply saved settings','应用已保存配置'),apply,'Apply requested for running service only.','cbi-button-apply');
    var stopBtn = button('stop',tr('Stop','停止'),stop,'Stop requested.','cbi-button-reset');
    var root = E('div', {'id':'tsubasa-client-dashboard'}, [
      E('h2', {}, tr('Tsubasa Client','Tsubasa 管理')),
      E('p', {'class':'cbi-map-descr'}, 'Tsubasa • OpenWrt alpha.2 candidate · Local authenticated management · Independent of Nikki routing'),
      E('div', {'class':'cbi-section'}, [
        E('h3', {}, tr('Service status','服务状态')),
        E('p', {}, ['Status: ',svc]),
        E('p', {}, ['Credential: ',cred]),
        E('p', {}, 'Local SOCKS readiness does not prove remote connectivity.'), E('p', {}, 'Credential is write-only. Never include private data in screenshots.')
      ]),
      E('div',{'class':'cbi-section'},[E('h3',{},tr('Path telemetry','四路径实时监测')),metricsInfo,E('div',{'style':'overflow:auto'},[E('table',{'class':'table'},[E('thead',{},[E('tr',{'class':'tr'},['Path','State','Min RTT','Upload loss','Download loss','Sent packets','Received packets'].map(function(h){return E('th',{'class':'th'},h);}))]),metricsRows])])]),
      E('div',{'class':'cbi-section'},[E('h3',{},tr('Import authorized YAML','导入已授权的 YAML')),E('p',{},'Choose an authorized local YAML file or paste it. Only supported Tsubasa records are loaded.'),fileInput,pasteBox,inspectButton,' ',importChoice,' ',useButton,importNote]),
      E('div', {'class':'cbi-section'}, [E('h3',{},tr('Configuration','连接配置'))].concat(form).concat([
        E('p',{},'Save persists these fields only. Apply reloads an already-running service; Start and Stop are explicit. Boot startup remains a separate administrator choice.'),
        save
      ])),
      E('div', {'class':'cbi-section'}, [
        E('h3',{},tr('Write-only credential','凭证（仅写入）')),
        E('p',{},'Existing PSK is never returned. Enter a new authorized 64-hex key to replace it. Use HTTPS LuCI on a trusted management network.'),
        E('label',{'for':'tsb-psk'},'New pre-shared key'),password,set
      ]),
      E('div',{'class':'cbi-section'},[
        E('h3',{},tr('Service controls','连接控制')),
        startBtn,' ',applyBtn,' ',stopBtn,message
      ])
    ]);
    poll.add(function() { return Promise.all([getStatus().then(refresh).catch(function(){refresh(null);}),getPaths().then(redrawPaths).catch(function(){redrawPaths(null);})]); }, 5);
    return root;
  },
  handleSaveApply: null,
  handleSave: null,
  handleReset: null
});
