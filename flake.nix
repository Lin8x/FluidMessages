{
  # FluidMessages Web on Nix: `nix run github:Lin8x/FluidMessages`, or add this flake's package to your system.
  # x86_64 computers, and aarch64 for Linux phones (PinePhone, Librem 5, NixOS on mobile) and ARM computers.
  description = "FluidMessages Web: your phone's texts, calls and chats on your computer";
  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
  outputs = { self, nixpkgs }:
    let
      systems = [ "x86_64-linux" "aarch64-linux" ];
      each = f: nixpkgs.lib.genAttrs systems (system: f nixpkgs.legacyPackages.${system});
    in {
      packages = each (pkgs: rec {
        default = pkgs.callPackage ./deploy/nix/package.nix { };
        fluidmessages-web = default;
      });
    };
}
