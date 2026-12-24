// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package mobile

import (
	"encoding/json"
	"fmt"
	"os"
	"reflect"
	"strings"
	"testing"
)

func profileYAMLGoodRow(name string) string {
	return fmt.Sprintf("  - {name: %q, type: tsubasa, server: vpn.example.invalid, port: 15300, password: synthetic-password-only, inner: '10.77.0.2/30', dns: 10.77.0.1}\n", name)
}

func profileYAMLImport(t *testing.T, input string) profileYAMLResult {
	t.Helper()
	raw, err := ImportProfileYAML(input)
	if err != nil {
		t.Fatal("synthetic import unexpectedly rejected")
	}
	var out profileYAMLResult
	if err := json.Unmarshal([]byte(raw), &out); err != nil {
		t.Fatal("returned profile JSON invalid")
	}
	if out.Accepted == nil || out.Skipped == nil {
		t.Fatal("accepted and skipped must be JSON arrays, not null")
	}
	return out
}

func profileYAMLReject(t *testing.T, label, source string) {
	t.Helper()
	out, err := ImportProfileYAML(source)
	if err == nil || out != "" {
		t.Fatalf("%s: structural rejection failed", label)
	}
	if strings.Contains(err.Error(), "NEVER_ECHO_SYNTHETIC_SECRET") {
		t.Fatalf("%s: structural diagnostic leaks scalar", label)
	}
}

func TestImportProfileYAMLGeneratorRoundTrip(t *testing.T) {
	// Exact synthetic outputs from the already verified offline HTML builder.
	raw, err := os.ReadFile("testdata/profile-import-synthetic-generated.yaml")
	if err != nil {
		t.Fatal("synthetic generator fixture missing")
	}
	wantRaw, err := os.ReadFile("testdata/profile-import-synthetic-expected.json")
	if err != nil {
		t.Fatal("synthetic expected fixture missing")
	}
	var want []importedYAMLProfile
	if err := json.Unmarshal(wantRaw, &want); err != nil {
		t.Fatal("synthetic expected fixture invalid")
	}
	resultJSON, err := ImportProfileYAML(string(raw))
	if err != nil {
		t.Fatal("generator fixture rejected")
	}
	if strings.Contains(resultJSON, "<script>") {
		t.Fatal("JSON must escape HTML-sensitive characters")
	}
	var got profileYAMLResult
	if err := json.Unmarshal([]byte(resultJSON), &got); err != nil {
		t.Fatal("result JSON invalid")
	}
	if len(got.Skipped) != 0 || got.IgnoredSections || !reflect.DeepEqual(got.Accepted, want) {
		t.Fatal("exact synthetic values (quotes, backslash, CJK, password, UDP) differ")
	}
}

func TestImportProfileYAMLExactPasswordAndNormalization(t *testing.T) {
	source := "proxies:\n" + profileYAMLGoodRow("Example")
	out := profileYAMLImport(t, source)
	if len(out.Accepted) != 1 || len(out.Skipped) != 0 || out.Accepted[0].UDPStreams {
		t.Fatal("valid row/default false failed")
	}
	source = strings.ReplaceAll(source, "synthetic-password-only", "\"  'quoted' \\\"double\\\" \\\\ exact # : !   \"")
	source = strings.ReplaceAll(source, "10.77.0.2/30", "10.77.0.2/01")
	source = strings.ReplaceAll(source, "port: 15300", "port: '015300'")
	source = strings.ReplaceAll(source, "dns: 10.77.0.1", "dns: 10.77.0.1, udp-streams: true")
	p := profileYAMLImport(t, source).Accepted[0]
	if p.Password != "  'quoted' \"double\" \\ exact # : !   " ||
		p.Inner != "10.77.0.2/1" || p.Port != 15300 || !p.UDPStreams {
		t.Fatal("quoted password or normalized port/prefix mismatch")
	}
	// Bare exclamation is a tag, but a quoted exclamation is ordinary data.
	out = profileYAMLImport(t, strings.ReplaceAll("proxies:\n"+profileYAMLGoodRow("Example"), "synthetic-password-only", "'!synthetic-password-only'"))
	if len(out.Accepted) != 1 || !strings.HasPrefix(out.Accepted[0].Password, "!") {
		t.Fatal("quoted exclamation incorrectly refused")
	}
}

func TestImportProfileYAMLUnsafeStructure(t *testing.T) {
	good := "proxies:\n" + profileYAMLGoodRow("Example")
	cases := map[string]string{
		"empty":                        "",
		"empty proxies":                "proxies: []",
		"no inline proxies":            "proxy-providers: {remote: {url: 'https://example.invalid/never-fetch'}}",
		"root bare sequence":           strings.TrimPrefix(good, "proxies:\n"),
		"duplicate root":               good + "proxies: []\n",
		"duplicate ignored":            good + "ignored: {nested: {x: 1, x: 2}}\n",
		"duplicate row":                strings.ReplaceAll(good, "port: 15300", "port: 15300, port: 15301"),
		"merge quoted":                 good + "ignored: {'<<': {a: b}}\n",
		"merge plain":                  good + "ignored: {<<: {a: b}}\n",
		"anchor ignored":               good + "ignored: &other [x]\n",
		"anchor and alias":             good + "ignored: [&other [x], *other]\n",
		"unknown alias":                good + "ignored: [*other]\n",
		"explicit builtin scalar tag":   good + "ignored: !!str hello\n",
		"explicit collection tag":       good + "ignored: !!seq [x]\n",
		"explicit arbitrary tag":        good + "ignored: !private NEVER_ECHO_SYNTHETIC_SECRET\n",
		"explicit bare scalar tag":      good + "ignored: ! value\n",
		"explicit bare collection tag":  good + "ignored: ! [x]\n",
		"explicit bare unicode column":  good + "ignored: {'中文': ! value}\n",
		"explicit tag multiline":        good + "ignored: !\n  [x]\n",
		"explicit tag key":              good + "ignored: {! key: value}\n",
		"multiple documents":           good + "---\nproxies: []\n",
		"non-string key":               good + "ignored: {123: value}\n",
		"oversize map key":             good + "ignored: {" + strings.Repeat("x", 129) + ": value}\n",
		"implicit timestamp ignored":    good + "ignored: 2026-12-24\n",
		"oversize scalar":              good + "ignored: \"" + strings.Repeat("x", profileYAMLMaxScalar+1) + "\"\n",
		"oversize UTF8 input":           good + "# " + strings.Repeat("中", profileYAMLMaxBytes/2),
		"invalid UTF8":                 good + "# " + string([]byte{0xff}),
		"depth limit":                  good + "ignored: " + strings.Repeat("[", 30) + "x" + strings.Repeat("]", 30),
		"node limit":                   good + "ignored: [" + strings.Repeat("x,", profileYAMLMaxNodes) + "x]\n",
		"collection event limit":       good + "ignored: [" + strings.Repeat("[],", profileYAMLMaxEvents/2) + "[]]\n",
		"malformed with secret":        good + "ignored: {NEVER_ECHO_SYNTHETIC_SECRET, [\n",
	}
	for label, input := range cases {
		t.Run(label, func(t *testing.T) { profileYAMLReject(t, label, input) })
	}
}

func TestImportProfileYAMLRowErrorsDoNotLeak(t *testing.T) {
	good := "proxies:\n" + profileYAMLGoodRow("Example")
	row := profileYAMLGoodRow("Second")
	cases := map[string]string{
		"other protocol": strings.ReplaceAll(row, "type: tsubasa", "type: vless"),
		"unknown field":  strings.ReplaceAll(row, "port: 15300", "port: 15300, NEVER_ECHO_SYNTHETIC_SECRET: true"),
		"url host":       strings.ReplaceAll(row, "vpn.example.invalid", "https://example.invalid"),
		"IPv6 host":      strings.ReplaceAll(row, "vpn.example.invalid", "'2001:db8::1'"),
		"extra port":     strings.ReplaceAll(row, "vpn.example.invalid", "'example.invalid:15300'"),
		"nonascii host":  strings.ReplaceAll(row, "vpn.example.invalid", "中文.invalid"),
		"IPv4 lead zero": strings.ReplaceAll(row, "vpn.example.invalid", "010.2.3.4"),
		"IPv4 high octet": strings.ReplaceAll(row, "vpn.example.invalid", "256.2.3.4"),
		"bad hostname":   strings.ReplaceAll(row, "vpn.example.invalid", "-bad.invalid"),
		"port 0":         strings.ReplaceAll(row, "15300", "0"),
		"port 65536":     strings.ReplaceAll(row, "15300", "65536"),
		"fraction port":  strings.ReplaceAll(row, "15300", "15.3"),
		"CIDR prefix 0":  strings.ReplaceAll(row, "10.77.0.2/30", "10.77.0.2/0"),
		"CIDR prefix 33": strings.ReplaceAll(row, "10.77.0.2/30", "10.77.0.2/33"),
		"CIDR extra":     strings.ReplaceAll(row, "10.77.0.2/30", "10.77.0.2/30/1"),
		"bad DNS":        strings.ReplaceAll(row, "10.77.0.1", "dns.example.invalid"),
		"short password": strings.ReplaceAll(row, "synthetic-password-only", "short"),
		"long password":  strings.ReplaceAll(row, "synthetic-password-only", strings.Repeat("x", 257)),
		"password DEL":   strings.ReplaceAll(row, "synthetic-password-only", "\"synthetic-password\\u007f-value\""),
		"password C0":    strings.ReplaceAll(row, "synthetic-password-only", "\"synthetic-password\\n-value\""),
		"password C1":    strings.ReplaceAll(row, "synthetic-password-only", "\"synthetic-password\\u0080-value\""),
		"password line":  strings.ReplaceAll(row, "synthetic-password-only", "\"synthetic-password\\u2028-value\""),
		"password supplementary": strings.ReplaceAll(row, "synthetic-password-only", "\"synthetic-password😀-value\""),
		"name format":    strings.ReplaceAll(row, "\"Second\"", "\"Sec\\u200Bond\""),
		"name line":      strings.ReplaceAll(row, "\"Second\"", "\"Sec\\u2029ond\""),
		"name emoji":     strings.ReplaceAll(row, "\"Second\"", "\"Second😀\""),
		"name long":      strings.ReplaceAll(row, "Second", strings.Repeat("x", 81)),
		"name duplicate": strings.ReplaceAll(row, "\"Second\"", "\"example\""),
		"UDP nonliteral": strings.ReplaceAll(row, "dns: 10.77.0.1", "dns: 10.77.0.1, udp-streams: yes"),
		"UDP null":       strings.ReplaceAll(row, "dns: 10.77.0.1", "dns: 10.77.0.1, udp-streams: null"),
		"nonmapping":     "  - NEVER_ECHO_SYNTHETIC_SECRET\n",
	}
	for label, bad := range cases {
		t.Run(label, func(t *testing.T) {
			res := profileYAMLImport(t, good+bad)
			if len(res.Accepted) != 1 || len(res.Skipped) != 1 ||
				!strings.HasPrefix(res.Skipped[0], "Row 2: ") ||
				strings.Contains(res.Skipped[0], "NEVER_ECHO_SYNTHETIC_SECRET") ||
				strings.Contains(res.Skipped[0], "synthetic-password-only") {
				t.Fatal("row must be skipped with generic diagnostic; prior valid row retained")
			}
		})
	}
}

func TestImportProfileYAMLBoundsAndIgnoredSections(t *testing.T) {
	var b strings.Builder
	b.WriteString("proxies:\n")
	for i := 1; i <= profileYAMLMaxRows; i++ {
		b.WriteString(profileYAMLGoodRow(fmt.Sprintf("Profile %d", i)))
	}
	out := profileYAMLImport(t, b.String())
	if len(out.Accepted) != profileYAMLMaxRows || len(out.Skipped) != 0 {
		t.Fatal("250 valid rows must be accepted")
	}
	b.WriteString(profileYAMLGoodRow("Profile 251"))
	profileYAMLReject(t, "row limit", b.String())

	out = profileYAMLImport(t, "\uFEFFproxies:\n"+profileYAMLGoodRow("Profile")+
		"proxy-providers: {ignored: {url: 'https://example.invalid/never-fetch'}}\n",
	)
	if !out.IgnoredSections || len(out.Accepted) != 1 || len(out.Skipped) != 0 {
		t.Fatal("other top sections should be ignored only after structural validation")
	}
	out = profileYAMLImport(t, "proxies: [{name: Unsupported, type: wireguard}]")
	if len(out.Accepted) != 0 || len(out.Skipped) != 1 {
		t.Fatal("all-invalid document must return empty accepted array and row diagnostics")
	}
}

func TestImportProfileYAMLRealGeneratorMalformedFixture(t *testing.T) {
	raw, err := os.ReadFile("testdata/profile-import-synthetic-malformed.yaml")
	if err != nil {
		t.Fatal("synthetic malformed fixture missing")
	}
	// The fixture is structurally valid YAML, but both rows have invalid
	// values. Preserve per-row validation instead of conflating semantic
	// rejection with the separate fail-closed structural-validation gate.
	out := profileYAMLImport(t, string(raw))
	wantSkipped := []string{
		"Row 1: invalid UDP port",
		"Row 2: invalid assigned IPv4/CIDR",
	}
	if len(out.Accepted) != 0 || out.IgnoredSections || !reflect.DeepEqual(out.Skipped, wantSkipped) {
		t.Fatal("invalid generator rows were not rejected with exact, secret-free row diagnostics")
	}
}

