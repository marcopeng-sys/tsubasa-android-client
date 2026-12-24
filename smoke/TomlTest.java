package io.github.marcopengsys.tsubasaclient;
public final class TomlTest {
 public static void main(String[] args){
  if(!Toml.quote("10.9.0.2/24").equals("\"10.9.0.2/24\""))throw new AssertionError("CIDR slash changed");
  if(!Toml.quote("10.77.0.2/30").equals("\"10.77.0.2/30\""))throw new AssertionError("CIDR slash changed");
  if(!Toml.quote("a/b\\c\"d").equals("\"a/b\\\\c\\\"d\""))throw new AssertionError("TOML escaping");
  System.out.println("TOML_BASIC_STRING_REGRESSION_PASS");
 }
}
