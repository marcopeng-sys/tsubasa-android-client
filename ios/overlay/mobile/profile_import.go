// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package mobile

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"strconv"
	"strings"
	"unicode"
	"unicode/utf8"

	"gopkg.in/yaml.v3"
)

const (
	profileYAMLMaxBytes   = 512 * 1024
	profileYAMLMaxDepth   = 24
	profileYAMLMaxEvents  = 24000
	profileYAMLMaxNodes   = 16000
	profileYAMLMaxRows    = 250
	profileYAMLMaxScalar  = 8192 // common Android/Windows UTF-16 limit
	profileYAMLMaxMapKey  = 128
	profileYAMLMaxRecord  = 4096
)

type importedYAMLProfile struct {
	Name       string `json:"name"`
	Server     string `json:"server"`
	Port       int    `json:"port"`
	Password   string `json:"password"`
	Inner      string `json:"inner"`
	DNS        string `json:"dns"`
	UDPStreams bool   `json:"udpStreams"`
}

type profileYAMLResult struct {
	Accepted        []importedYAMLProfile `json:"accepted"`
	Skipped         []string              `json:"skipped"`
	IgnoredSections bool                  `json:"ignoredSections"`
}

// ImportProfileYAML parses one bounded local inline-proxies YAML document.
// It never constructs objects from YAML, reads a file, fetches a URL, or
// executes any node. The returned JSON contains actual accepted passwords:
// the trusted local App must handle it as sensitive data and not log it.
// Errors/skipped rows contain fixed messages and 1-based row numbers only.
func ImportProfileYAML(input string) (result string, err error) {
	// Keep the mobile boundary panic-safe and never propagate a parser panic
	// or error string: a malformed YAML diagnostic can include user secrets.
	defer func() {
		if recover() != nil {
			result = ""
			err = errors.New("YAML parser rejected the document")
		}
	}()
	if len(input) == 0 || len(input) > profileYAMLMaxBytes {
		return "", errors.New("YAML must be 1–512 KiB of UTF-8 input")
	}
	if !utf8.ValidString(input) {
		return "", errors.New("YAML must be valid UTF-8")
	}
	input = strings.TrimPrefix(input, "\uFEFF")
	// The pinned yaml.v3 public API parses a representation tree; there is no
	// exported streaming event parser. Bound source bytes before Decode,
	// then enforce the depth/node/event-equivalent limits over the complete
	// representation before interpreting *any* profiles, including ignored
	// top-level sections. Never decode a Node into arbitrary Go values.
	dec := yaml.NewDecoder(strings.NewReader(input))
	var doc yaml.Node
	if e := dec.Decode(&doc); e != nil || doc.Kind != yaml.DocumentNode || len(doc.Content) != 1 {
		return "", errors.New("Invalid YAML document")
	}
	var extra yaml.Node
	if e := dec.Decode(&extra); e != io.EOF {
		return "", errors.New("Expected exactly one YAML document")
	}
	budget := profileYAMLBudget{events: 4, lines: profileYAMLSourceLines(input)}
	root := doc.Content[0]
	if e := budget.check(root, 0); e != nil {
		return "", e
	}
	if root.Kind != yaml.MappingNode {
		return "", errors.New("Expected a YAML mapping with inline proxies")
	}
	top := profileYAMLMap(root)
	rows, ok := top["proxies"]
	if !ok || rows.Kind != yaml.SequenceNode {
		return "", errors.New("Inline proxies sequence required; remote providers are not supported")
	}
	if len(rows.Content) == 0 || len(rows.Content) > profileYAMLMaxRows {
		return "", errors.New("Expected 1–250 inline proxy rows")
	}
	out := profileYAMLResult{
		Accepted:        make([]importedYAMLProfile, 0, len(rows.Content)),
		Skipped:         make([]string, 0),
		IgnoredSections: len(top) > 1,
	}
	names := make(map[string]bool, len(rows.Content))
	for i, row := range rows.Content {
		p, e := profileYAMLRow(row)
		if e == nil && names[strings.ToLower(p.Name)] {
			e = errors.New("duplicate display name")
		}
		if e == nil {
			// Size is bounded even for extensively escaped text.
			b, encodeErr := json.Marshal(p)
			if encodeErr != nil || len(b) > profileYAMLMaxRecord {
				e = errors.New("profile record exceeds limit")
			}
		}
		if e != nil {
			out.Skipped = append(out.Skipped, fmt.Sprintf("Row %d: %s", i+1, e.Error()))
			continue
		}
		names[strings.ToLower(p.Name)] = true
		out.Accepted = append(out.Accepted, p)
	}
	b, e := json.Marshal(out) // escapes <, > and &; UI must still render text.
	if e != nil {
		return "", errors.New("Could not encode accepted profiles")
	}
	return string(b), nil
}

type profileYAMLBudget struct {
	nodes, events int
	lines         [][]rune
}

// yaml.v3 v3.0.1 sets TaggedStyle for explicit tags other than the bare
// non-specific "!" tag. Its node source mark starts at the tag when present;
// inspect that precise node start position to catch bare ! as well. Quoted
// scalar data beginning with ! is not a tag. This is not a YAML lexer/parser.
func profileYAMLSourceLines(input string) [][]rune {
	input = strings.ReplaceAll(input, "\r\n", "\n")
	input = strings.Map(func(r rune) rune {
		if r == '\r' || r == '\u0085' || r == '\u2028' || r == '\u2029' {
			return '\n'
		}
		return r
	}, input)
	parts := strings.Split(input, "\n")
	lines := make([][]rune, len(parts))
	for i, s := range parts {
		lines[i] = []rune(s)
	}
	return lines
}

func (b *profileYAMLBudget) beginsExplicitTag(n *yaml.Node) bool {
	if n.Line < 1 || n.Line > len(b.lines) || n.Column < 1 {
		return false
	}
	line := b.lines[n.Line-1]
	return n.Column <= len(line) && line[n.Column-1] == '!'
}

func (b *profileYAMLBudget) check(n *yaml.Node, depth int) error {
	if n == nil || depth > profileYAMLMaxDepth {
		return errors.New("YAML nesting limit exceeded")
	}
	b.nodes++
	b.events++
	if n.Kind == yaml.MappingNode || n.Kind == yaml.SequenceNode {
		b.events++ // collection start and end
	}
	if b.nodes > profileYAMLMaxNodes || b.events > profileYAMLMaxEvents {
		return errors.New("YAML structure limit exceeded")
	}
	if n.Kind == yaml.AliasNode || n.Alias != nil || n.Anchor != "" ||
		n.Style&yaml.TaggedStyle != 0 || b.beginsExplicitTag(n) {
		return errors.New("YAML aliases, anchors and explicit tags are not supported")
	}
	switch n.Kind {
	case yaml.ScalarNode:
		if len(n.Content) != 0 || profileYAMLUTF16Units(n.Value) > profileYAMLMaxScalar {
			return errors.New("YAML scalar limit exceeded")
		}
		switch n.Tag {
		case "!!str", "!!bool", "!!int", "!!float", "!!null":
			return nil
		default:
			return errors.New("Unsupported YAML scalar tag")
		}
	case yaml.SequenceNode:
		if n.Tag != "!!seq" {
			return errors.New("Unsupported YAML sequence tag")
		}
		for _, child := range n.Content {
			if e := b.check(child, depth+1); e != nil {
				return e
			}
		}
	case yaml.MappingNode:
		if n.Tag != "!!map" || len(n.Content)%2 != 0 {
			return errors.New("Invalid YAML mapping")
		}
		keys := make(map[string]bool, len(n.Content)/2)
		for i := 0; i < len(n.Content); i += 2 {
			k := n.Content[i]
			if e := b.check(k, depth+1); e != nil {
				return e
			}
			if k.Kind != yaml.ScalarNode || k.Tag != "!!str" ||
				k.Value == "" || k.Value == "<<" ||
				profileYAMLUTF16Units(k.Value) > profileYAMLMaxMapKey || keys[k.Value] {
				return errors.New("Non-string, merge, duplicate or oversized YAML mapping key")
			}
			keys[k.Value] = true
			if e := b.check(n.Content[i+1], depth+1); e != nil {
				return e
			}
		}
	default:
		return errors.New("Unsupported YAML node")
	}
	return nil
}

// Called only after the complete mapping has been structurally validated.
func profileYAMLMap(n *yaml.Node) map[string]*yaml.Node {
	m := make(map[string]*yaml.Node, len(n.Content)/2)
	for i := 0; i < len(n.Content); i += 2 {
		m[n.Content[i].Value] = n.Content[i+1]
	}
	return m
}

func profileYAMLScalar(m map[string]*yaml.Node, key string) (string, bool) {
	n, ok := m[key]
	if !ok || n.Kind != yaml.ScalarNode || n.Tag == "!!null" {
		return "", false
	}
	// The representation's scalar value is used, not YAML conversion to
	// int/bool/objects (quoted and escaped credentials preserve their value).
	return n.Value, true
}

func profileYAMLRow(row *yaml.Node) (importedYAMLProfile, error) {
	var p importedYAMLProfile
	if row.Kind != yaml.MappingNode {
		return p, errors.New("profile must be a mapping")
	}
	m := profileYAMLMap(row)
	typ, ok := profileYAMLScalar(m, "type")
	if !ok || typ != "tsubasa" {
		return p, errors.New("unsupported protocol; Tsubasa only")
	}
	for key := range m {
		switch key {
		case "name", "type", "server", "port", "password", "inner", "dns", "udp-streams":
		default:
			return p, errors.New("unsupported profile field")
		}
	}
	name, ok := profileYAMLScalar(m, "name")
	if !ok || !profileYAMLCleanBMP(name, true) {
		return p, errors.New("invalid display name")
	}
	name = strings.TrimSpace(name)
	if n := profileYAMLUTF16Units(name); n < 1 || n > 80 {
		return p, errors.New("invalid display name")
	}
	host, ok := profileYAMLScalar(m, "server")
	if !ok || !profileYAMLHostname(host) {
		return p, errors.New("invalid server hostname or IPv4")
	}
	portText, ok := profileYAMLScalar(m, "port")
	port, portOK := profileYAMLInt(portText, 9, 1, 65535)
	if !ok || !portOK {
		return p, errors.New("invalid UDP port")
	}
	password, ok := profileYAMLScalar(m, "password")
	if n := profileYAMLUTF16Units(password); !ok || !profileYAMLCleanBMP(password, false) || n < 16 || n > 256 {
		return p, errors.New("invalid password length or characters")
	}
	inner, ok := profileYAMLScalar(m, "inner")
	parts := strings.Split(inner, "/")
	if !ok || len(parts) != 2 || !profileYAMLIPv4(parts[0]) {
		return p, errors.New("invalid assigned IPv4/CIDR")
	}
	prefix, valid := profileYAMLInt(parts[1], 2, 1, 32)
	if !valid {
		return p, errors.New("invalid assigned IPv4/CIDR")
	}
	dns, ok := profileYAMLScalar(m, "dns")
	if !ok || !profileYAMLIPv4(dns) {
		return p, errors.New("invalid IPv4 DNS")
	}
	udp := false
	if _, present := m["udp-streams"]; present {
		s, ok := profileYAMLScalar(m, "udp-streams")
		if !ok || (s != "true" && s != "false") {
			return p, errors.New("invalid UDP streams flag")
		}
		udp = s == "true"
	}
	p = importedYAMLProfile{
		Name: name, Server: host, Port: port, Password: password,
		Inner: parts[0] + "/" + strconv.Itoa(prefix), DNS: dns, UDPStreams: udp,
	}
	return p, nil
}

func profileYAMLUTF16Units(s string) int {
	n := 0
	for _, r := range s {
		n++
		if r > 0xFFFF {
			n++
		}
	}
	return n
}

func profileYAMLCleanBMP(s string, name bool) bool {
	if !utf8.ValidString(s) {
		return false
	}
	for _, r := range s {
		if r > 0xFFFF || (r >= 0xD800 && r <= 0xDFFF) ||
			unicode.IsControl(r) || r == '\u2028' || r == '\u2029' ||
			(name && unicode.Is(unicode.Cf, r)) {
			return false
		}
	}
	return true
}

func profileYAMLInt(s string, digits, min, max int) (int, bool) {
	if len(s) == 0 || len(s) > digits {
		return 0, false
	}
	for i := 0; i < len(s); i++ {
		if s[i] < '0' || s[i] > '9' {
			return 0, false
		}
	}
	n, err := strconv.Atoi(s)
	return n, err == nil && n >= min && n <= max
}

func profileYAMLIPv4(s string) bool {
	parts := strings.Split(s, ".")
	if len(parts) != 4 {
		return false
	}
	for _, part := range parts {
		if len(part) > 1 && part[0] == '0' {
			return false
		}
		if _, ok := profileYAMLInt(part, 3, 0, 255); !ok {
			return false
		}
	}
	return true
}

func profileYAMLHostname(s string) bool {
	if len(s) < 1 || len(s) > 253 {
		return false
	}
	numeric := true
	for i := 0; i < len(s); i++ {
		c := s[i]
		if c != '.' && (c < '0' || c > '9') {
			numeric = false
		}
	}
	if numeric {
		return profileYAMLIPv4(s)
	}
	alphaNum := func(c byte) bool {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
	}
	for _, label := range strings.Split(s, ".") {
		if len(label) < 1 || len(label) > 63 || !alphaNum(label[0]) || !alphaNum(label[len(label)-1]) {
			return false
		}
		for i := 0; i < len(label); i++ {
			if label[i] != '-' && !alphaNum(label[i]) {
				return false
			}
		}
	}
	return true
}

