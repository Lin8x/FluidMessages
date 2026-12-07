# FluidMessages Web for Nix and NixOS, from the release AppImage. scripts/update-packages updates the version and hash.
#   nix run github:Lin8x/FluidMessages
{ lib, appimageTools, fetchurl }:
let
  pname = "fluidmessages-web";
  version = "0.71.0";
  src = fetchurl {
    url = "https://github.com/Lin8x/FluidMessages/releases/download/v${version}/FluidMessages-Web-${version}-Linux-x86_64.AppImage";
    hash = "sha256-6u8/ahvgAe/vYjqTKhNcS4UFo5A9zHEuDKW1M99nngM=";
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
    platforms = [ "x86_64-linux" ];
  };
}
