package io.github.marcopengsys.tsubasaclient;
/** TOML basic strings, not JSON: slash is never escaped. Inputs are validated single-line. */
final class Toml {
    private Toml(){}
    static String quote(String value) {
        return "\"" + value.replace("\\","\\\\").replace("\"","\\\"") + "\"";
    }
}
