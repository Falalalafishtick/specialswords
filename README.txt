Build:  mvn clean package   (needs Java 25 + Maven)
Output: target/RankedSwords-1.0.0.jar -> put in your Paper 1.21.11 server's /plugins folder
Usage:  /swords give <player> <strike|lifestealer|dash|frost|venom|blaze|blink|mace|spear>   (permission: swords.give, op by default)

Textures:
  Zip of RankedSwordsPack = resource pack. Host it and set resource-pack / resource-pack-sha1 in server.properties.
  The plugin applies the textures through the item_model component (config.yml: custom-models).
  Set custom-models: false if you don't use the pack, otherwise players without it see missing-texture cubes.
