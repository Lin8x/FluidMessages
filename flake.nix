{
  # FluidMessages Web on Nix: `nix run github:Lin8x/FluidMessages`, or add this flake's package to your system.
  description = "FluidMessages Web: your phone's texts, calls and chats on your computer";
  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
  outputs = { self, nixpkgs }:
    let pkgs = nixpkgs.legacyPackages.x86_64-linux;
    in {
      packages.x86_64-linux.default = pkgs.callPackage ./deploy/nix/package.nix { };
      packages.x86_64-linux.fluidmessages-web = self.packages.x86_64-linux.default;
    };
}
