# FluidMessages Web for Nix and NixOS, from the release AppImage. scripts/update-packages updates the version and hashes.
#   nix run github:Lin8x/FluidMessages
{ lib, stdenv, appimageTools, fetchurl }:
let
  pname = "fluidmessages-web";
  version = "0.82.1";
  # x86_64 computers, and aarch64 for Linux phones (PinePhone, Librem 5) and ARM computers.
  hashes = {
    x86_64-linux = "sha256-SlUnx+s84S0VQP7UUkx5y5IL0A8PBoo7ymcQ3spgL6c=";
    aarch64-linux = "sha256-4thmxGpuOPnt+1KKMuquY5oim+dk+qKDBadKJ6W8dqA=";
  };
  arch = { x86_64-linux = "x86_64"; aarch64-linux = "aarch64"; }.${stdenv.hostPlatform.system};
  src = fetchurl {
    url = "https://github.com/Lin8x/FluidMessages/releases/download/v${version}/FluidMessages-Web-${version}-Linux-${arch}.AppImage";
    hash = hashes.${stdenv.hostPlatform.system};
  };
  contents = appimageTools.extractType2 { inherit pname version src; };
in
appimageTools.wrapType2 {
  inherit pname version src;
  extraInstallCommands = ''
    install -Dm644 ${contents}/fluidmessages-web.desktop $out/share/applications/fluidmessages-web.desktop
    install -Dm644 ${contents}/fluidmessages-web.png $out/share/icons/hicolor/512x512/apps/fluidmessages-web.png
  '';
  meta = {
    description = "Your phone's texts, calls and chats on your computer";
    homepage = "https://github.com/Lin8x/FluidMessages";
    license = lib.licenses.asl20;
    mainProgram = "fluidmessages-web";
    platforms = lib.attrNames (lib.filterAttrs (_: hash: hash != "") hashes);
  };
}
