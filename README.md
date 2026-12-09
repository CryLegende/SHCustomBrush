<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHCustomBrush

*Table de lots du brossage des blocs suspects : objets du jeu, objets personnalisés ou commandes.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Table de lots du brossage des blocs suspects (sable et gravier). Au premier coup de pinceau sur un bloc vide, une
entrée de `LootTable` est tirée au sort selon les poids et cachée dans le bloc : le joueur la voit dedans pendant le
brossage. À la fin, le lot de l'entrée est donné tel qu'il est écrit dans `config.yml` à ce moment-là.

Trois sortes de lots :

- **Objet du jeu** (`material`, `amount`) : sort du bloc comme un loot normal, objet neuf sans aucune donnée, à la
  quantité exacte.
- **Commandes** (`commands`, `icon`) : pour un objet qu'un plugin crée (clé, bouteille d'EXP, spawner…), lancées par
  la console avec `%player%`. Le plugin donne son objet comme partout ailleurs, il est donc toujours identique aux
  autres et s'empile avec eux. `icon` est l'objet vu dans le bloc pendant le brossage.
- **Objet personnalisé** (`serializedItem`) : écrit par `/shcustombrush add` pour un objet qu'aucun plugin ne donne.

Une entrée retirée de la table entre le premier coup de pinceau et la fin du brossage ne donne rien (la console le
dit). Les spawners donnés autrefois avec une position de bloc dans leurs données (ils ne s'empilaient pas) sont
remplacés par le spawner normal : dans l'inventaire et le coffre de l'End d'un joueur à sa connexion, dans un
conteneur posé quand un joueur l'ouvre, dans l'inventaire du joueur après un ramassage, à la fermeture d'un
inventaire et toutes les 30 s environ.

Utilisé sur : **Opale**.

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shcustombrush add <nom> <chance>` | — | Ajoute l'objet en main à la table (remplace l'entrée `<nom>` si elle existe) : un objet du jeu sans nom ni données est écrit en `material`/`amount`, tout autre objet en `serializedItem`. | `shcustombrush.admin.add` |
| `/shcustombrush remove <nom>` | — | Retire une entrée. | `shcustombrush.admin.remove` |
| `/shcustombrush list` | — | Liste les entrées, leur poids et leur part du total. | `shcustombrush.admin.list` |
| `/shcustombrush reload` | — | Relit `config.yml` et `messages.yml`. Un fichier illisible ne change rien. | `shcustombrush.admin.reload` |

Sans argument, ou avec une sous-commande inconnue, une ligne d'usage ne liste que les sous-commandes permises à l'expéditeur. Seul `add` demande un joueur (objet en main) ; les autres marchent depuis la console.

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shcustombrush.admin` | Toute l'administration (parent des quatre nœuds suivants). | `op` |
| `shcustombrush.admin.add` | Ajouter l'objet en main à la table de loot. | `op` |
| `shcustombrush.admin.remove` | Retirer une entrée. | `op` |
| `shcustombrush.admin.list` | Lister la table de loot. | `op` |
| `shcustombrush.admin.reload` | Recharger la configuration. | `op` |

`config.yml` contient à la fois les réglages et la table `LootTable`, que `add` et `remove` réécrivent ; les commentaires du fichier sont conservés.

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHCustomBrush/
├── <a href="src/main/resources/config.yml">config.yml</a>
└── <a href="src/main/resources/messages.yml">messages.yml</a>
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
