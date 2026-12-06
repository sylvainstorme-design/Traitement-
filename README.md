# Mon traitement (Android)

Application Android avec un **widget d'écran d'accueil** pour cocher ses médicaments du jour, et une **vraie alarme** à chaque heure de prise.

- Widget : le jour, chaque médicament avec dosage et heure, une case à toucher une fois pris.
- Les cases repartent à zéro chaque jour à minuit. Historique des 14 derniers jours dans l'application.
- Alarme à 8h00 et 21h30 (selon la liste) qui sonne même écran éteint, jusqu'à « C'est pris ».
- Liste modifiable dans l'application. Préremplie : RITALINE 60 mg à 8h00, QUETIAPINE 600 mg et TERALITHE 1600 mg à 21h30.

## Installer sur la tablette

1. Sur la tablette, ouvrez https://github.com/sylvainstorme-design/Traitement-/releases/latest/download/MonTraitement.apk
2. Ouvrez le fichier téléchargé. Si Android le demande, autorisez « Installer des applis inconnues » pour votre navigateur, puis revenez et touchez **Installer**.
3. Ouvrez « Mon traitement », acceptez les notifications, puis touchez **Ajouter le widget sur l'écran d'accueil**.

L'application est construite automatiquement par GitHub (onglet Actions) à chaque modification. L'ancienne version web est dans le dossier `web/`.

---

# Clavier BT (Android)

Transforme la tablette en **clavier et souris Bluetooth** pour un PC Windows, sans rien installer sur le PC.

![Clavier, tablette en largeur](clavier/captures/clavier-paysage.png)

- Clavier AZERTY complet à l'écran : touches F1–F12, flèches, Ctrl, Alt, AltGr, Win, Verr. Maj (avec voyant).
- Avec Maj (ou Verr. Maj), les chiffres et symboles du haut des touches s'affichent en grand et en bleu ; avec AltGr, les caractères AltGr (@, #, €…) en orange.
- Bouton « ⟳ Reconnecter » pour relancer la connexion au PC en un geste.
- Zone de texte : écrivez ou **dictez** un texte avec le clavier de la tablette, puis « Envoyer » pour le taper sur le PC.
- **Pavé tactile** (souris) : un doigt déplace, toucher = clic, deux doigts = défiler ou clic droit, double toucher maintenu = glisser-déposer. Tablette en hauteur : pavé tactile et clavier ensemble ; en largeur : bouton « Souris ».
- Raccourcis en un geste : Copier, Coller, Annuler, Alt+Tab, Bureau, Ctrl+Alt+Suppr, volume, lecture/pause…
- Se reconnecte tout seul au dernier PC utilisé.
- Nécessite Android 9 ou plus récent, et le clavier du PC réglé en « Français ».

## Installer et associer

1. Sur la tablette, ouvrez https://github.com/sylvainstorme-design/Traitement-/releases/latest/download/ClavierBT.apk et installez-le (comme pour « Mon traitement »).
2. Ouvrez « Clavier BT », acceptez l'autorisation « Appareils à proximité », puis touchez **Ordinateur… › Associer un nouveau PC**.
3. Sur le PC : **Paramètres › Bluetooth et appareils › Ajouter un appareil › Bluetooth**, choisissez la tablette et acceptez le code des deux côtés.
4. Le voyant passe au vert : tout ce que vous tapez sur la tablette s'écrit sur le PC.

### Si la connexion se coupe

- L'application se reconnecte toute seule ; toucher une touche relance aussi la connexion.
- Une notification « Clavier BT » reste affichée : c'est elle qui garde la connexion quand l'écran s'éteint ou qu'on change d'application. « Arrêter » dans la notification coupe tout.
- Sur le PC : Gestionnaire de périphériques › Bluetooth › votre adaptateur › Propriétés › Gestion de l'alimentation › décocher « Autoriser l'ordinateur à éteindre ce périphérique pour économiser l'énergie ».

Si la tablette était déjà associée au PC avant, supprimez-la d'abord dans le Bluetooth du PC, puis refaites l'association avec l'application ouverte.

| Tablette en hauteur | Mode souris |
|---|---|
| ![Portrait](clavier/captures/clavier-portrait.png) | ![Souris](clavier/captures/souris-paysage.png) |
| **Maj : chiffres en couleur** | **AltGr** |
| ![Maj](clavier/captures/clavier-maj.png) | ![AltGr](clavier/captures/clavier-altgr.png) |
