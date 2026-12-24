'use strict';
'require view';
'require rpc';
'require poll';
'require ui';

var object = 'tsubasa.client';
var getSettings = rpc.declare({ object: object, method: 'settings', expect: { '': {} } });
var getStatus = rpc.declare({ object: object, method: 'status', expect: { '': {} } });
var saveSettings = rpc.declare({ object: object, method: 'save_settings',
  params: ['enabled', 'server', 'port', 'inner', 'dns', 'socks_port', 'paths', 'udp_streams'], expect: { '': {} } });
var savePsk = rpc.declare({ object: object, method: 'set_psk', params: ['psk'], expect: { '': {} } });
var start = rpc.declare({ object: object, method: 'start', expect: { '': {} } });
var apply = rpc.declare({ object: object, method: 'apply', expect: { '': {} } });
var stop = rpc.declare({ object: object, method: 'stop', expect: { '': {} } });

return view.extend({
  load: function() { return Promise.all([getSettings(), getStatus()]); },
  render: function(data) {
    var cfg = data[0] || {}, nodes = {}, buttons = [], busy = false;
    var svc = E('strong', {'id': 'tsb-state'}, 'Unavailable');
    var cred = E('strong', {'id': 'tsb-credential'}, 'Unknown');
    var message = E('p', {'id': 'tsb-message', 'aria-live': 'polite'}, '');
    var refresh = function(s) {
      if (!s || s.ok !== true) { svc.textContent = 'Unavailable'; cred.textContent = 'Unknown'; return; }
      svc.textContent = s.state === 'running' ? 'Local SOCKS service ready' :
          s.state === 'starting' ? 'Starting' : 'Stopped';
      cred.textContent = s.credential_configured === true ? 'Configured (not displayed)' : 'Not configured';
    };
    refresh(data[1]);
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
      input('enabled','checkbox','0','Enable configuration'),
      input('server','text','','Server IPv4'),
      input('port','number','15300','Server UDP port'),
      input('inner','text','','Assigned inner IPv4 / CIDR'),
      input('dns','text','','Assigned DNS IPv4'),
      input('socks_port','number','1089','Local SOCKS5 port'),
      input('paths','number','4','Transport paths (1–4)'),
      input('udp_streams','checkbox','0','Experimental UDP streams')
    ];
    var save = button('save','Save settings',function() {
      return saveSettings(value('enabled'),value('server'),value('port'),value('inner'),value('dns'),value('socks_port'),value('paths'),value('udp_streams'));
    },'Settings saved. No service start or restart was requested.','cbi-button-save');
    var set = button('save-psk','Save new PSK',function() {
      return savePsk(password.value);
    },'New PSK stored. Existing service was not restarted.','cbi-button-save',function(){password.value='';});
    var startBtn = button('start','Start',start,'Start requested; check local service status.','cbi-button-action');
    var applyBtn = button('apply','Apply saved settings',apply,'Apply requested for running service only.','cbi-button-apply');
    var stopBtn = button('stop','Stop',stop,'Stop requested.','cbi-button-reset');
    var root = E('div', {'id':'tsubasa-client-dashboard'}, [
      E('h2', {}, 'Tsubasa Client'),
      E('p', {'class':'cbi-map-descr'}, 'Independent OpenWrt client · noncommercial alpha.1 · local SOCKS5 only. No routing, firewall, DNS or Nikki takeover.'),
      E('div', {'class':'cbi-section'}, [
        E('h3', {}, 'Service status'),
        E('p', {}, ['Status: ',svc]),
        E('p', {}, ['Credential: ',cred]),
        E('p', {}, 'Tunnel RTT / paths: — (not exposed by the installed base package). Local readiness does not prove remote connectivity.')
      ]),
      E('div', {'class':'cbi-section'}, [E('h3',{},'Configuration')].concat(form).concat([
        E('p',{},'Save persists these fields only. Apply reloads an already-running service; Start and Stop are explicit. Boot startup remains a separate administrator choice.'),
        save
      ])),
      E('div', {'class':'cbi-section'}, [
        E('h3',{},'Write-only credential'),
        E('p',{},'Existing PSK is never returned. Enter a new authorized 64-hex key to replace it. Use HTTPS LuCI on a trusted management network.'),
        E('label',{'for':'tsb-psk'},'New pre-shared key'),password,set
      ]),
      E('div',{'class':'cbi-section'},[
        E('h3',{},'Service controls'),
        startBtn,' ',applyBtn,' ',stopBtn,message
      ])
    ]);
    poll.add(function() { return getStatus().then(refresh).catch(function(){refresh(null);}); }, 5);
    return root;
  },
  handleSaveApply: null,
  handleSave: null,
  handleReset: null
});
