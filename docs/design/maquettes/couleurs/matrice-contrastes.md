# Matrice de contraste des roles proposes (GOU-3622)

Genere par `docs/design/outils/contraste-roles.mjs` depuis `couleurs-roles.json` (formule WCAG 2.x). Seuils : texte 4,5:1, grand texte et composant 3:1, `info` sans seuil.

| Couple (texte ou composant / fond) | Type | clair | sombre-a | sombre-b |
|---|---|---|---|---|
| `text.primary` / `surface.page` | texte | #004A63 / #F4F4F4 : **8,84** ok | #E9F0F2 / #0F1A1F : **15,33** ok | #E6F5F1 / #0A1F1D : **15,24** ok |
| `text.primary` / `surface.card` | texte | #004A63 / #FFFFFF : **9,72** ok | #E9F0F2 / #16232A : **13,92** ok | #E6F5F1 / #102A27 : **13,52** ok |
| `text.primary` / `surface.raised` | texte | #004A63 / #FFFFFF : **9,72** ok | #E9F0F2 / #1E2D35 : **12,29** ok | #E6F5F1 / #173632 : **11,61** ok |
| `text.primary` / `surface.band` | texte | #004A63 / #E6F6F1 : **8,71** ok | #E9F0F2 / #143039 : **12,05** ok | #E6F5F1 / #0E3834 : **11,44** ok |
| `text.primary` / `surface.sunken` | texte | #004A63 / #EBEEEF : **8,34** ok | #E9F0F2 / #0B1418 : **16,15** ok | #E6F5F1 / #071715 : **16,37** ok |
| `text.primary` / `surface.header` | texte | #004A63 / #FFFFFF : **9,72** ok | #E9F0F2 / #16232A : **13,92** ok | #E6F5F1 / #102A27 : **13,52** ok |
| `text.secondary` / `surface.page` | texte | #3B5A65 / #F4F4F4 : **6,73** ok | #B4C4CA / #0F1A1F : **9,84** ok | #A9CDC5 / #0A1F1D : **9,97** ok |
| `text.secondary` / `surface.card` | texte | #3B5A65 / #FFFFFF : **7,40** ok | #B4C4CA / #16232A : **8,94** ok | #A9CDC5 / #102A27 : **8,84** ok |
| `text.secondary` / `surface.raised` | texte | #3B5A65 / #FFFFFF : **7,40** ok | #B4C4CA / #1E2D35 : **7,89** ok | #A9CDC5 / #173632 : **7,59** ok |
| `text.secondary` / `surface.band` | texte | #3B5A65 / #E6F6F1 : **6,63** ok | #B4C4CA / #143039 : **7,73** ok | #A9CDC5 / #0E3834 : **7,48** ok |
| `text.secondary` / `surface.sunken` | texte | #3B5A65 / #EBEEEF : **6,35** ok | #B4C4CA / #0B1418 : **10,37** ok | #A9CDC5 / #071715 : **10,70** ok |
| `text.secondary` / `surface.header` | texte | #3B5A65 / #FFFFFF : **7,40** ok | #B4C4CA / #16232A : **8,94** ok | #A9CDC5 / #102A27 : **8,84** ok |
| `text.tertiary` / `surface.page` | texte | #576B73 / #F4F4F4 : **5,08** ok | #93A7AE / #0F1A1F : **7,05** ok | #88AEA6 / #0A1F1D : **7,05** ok |
| `text.tertiary` / `surface.card` | texte | #576B73 / #FFFFFF : **5,59** ok | #93A7AE / #16232A : **6,41** ok | #88AEA6 / #102A27 : **6,26** ok |
| `text.tertiary` / `surface.raised` | texte | #576B73 / #FFFFFF : **5,59** ok | #93A7AE / #1E2D35 : **5,65** ok | #88AEA6 / #173632 : **5,37** ok |
| `text.tertiary` / `surface.band` | texte | #576B73 / #E6F6F1 : **5,01** ok | #93A7AE / #143039 : **5,54** ok | #88AEA6 / #0E3834 : **5,30** ok |
| `text.tertiary` / `surface.sunken` | texte | #576B73 / #EBEEEF : **4,79** ok | #93A7AE / #0B1418 : **7,43** ok | #88AEA6 / #071715 : **7,57** ok |
| `text.accent` / `surface.page` | texte | #00785F / #F4F4F4 : **4,96** ok | #00DE9F / #0F1A1F : **10,06** ok | #00DE9F / #0A1F1D : **9,74** ok |
| `text.accent` / `surface.card` | texte | #00785F / #FFFFFF : **5,45** ok | #00DE9F / #16232A : **9,14** ok | #00DE9F / #102A27 : **8,64** ok |
| `text.accent` / `surface.raised` | texte | #00785F / #FFFFFF : **5,45** ok | #00DE9F / #1E2D35 : **8,06** ok | #00DE9F / #173632 : **7,42** ok |
| `text.accent` / `surface.band` | texte | #00785F / #E6F6F1 : **4,89** ok | #00DE9F / #143039 : **7,90** ok | #00DE9F / #0E3834 : **7,31** ok |
| `text.accent` / `surface.sunken` | texte | #00785F / #EBEEEF : **4,68** ok | #00DE9F / #0B1418 : **10,60** ok | #00DE9F / #071715 : **10,46** ok |
| `text.link` / `surface.page` | texte | #006A86 / #F4F4F4 : **5,61** ok | #67D2EC / #0F1A1F : **10,11** ok | #72D7EE / #0A1F1D : **10,33** ok |
| `text.link` / `surface.card` | texte | #006A86 / #FFFFFF : **6,17** ok | #67D2EC / #16232A : **9,18** ok | #72D7EE / #102A27 : **9,16** ok |
| `text.link` / `surface.raised` | texte | #006A86 / #FFFFFF : **6,17** ok | #67D2EC / #1E2D35 : **8,10** ok | #72D7EE / #173632 : **7,87** ok |
| `text.link` / `surface.band` | texte | #006A86 / #E6F6F1 : **5,52** ok | #67D2EC / #143039 : **7,94** ok | #72D7EE / #0E3834 : **7,75** ok |
| `text.link` / `surface.sunken` | texte | #006A86 / #EBEEEF : **5,29** ok | #67D2EC / #0B1418 : **10,65** ok | #72D7EE / #071715 : **11,09** ok |
| `text.link` / `surface.header` | texte | #006A86 / #FFFFFF : **6,17** ok | #67D2EC / #16232A : **9,18** ok | #72D7EE / #102A27 : **9,16** ok |
| `text.link-visited` / `surface.page` | texte | #5B4A8E / #F4F4F4 : **6,78** ok | #C7B8F5 / #0F1A1F : **9,77** ok | #CBBDF6 / #0A1F1D : **9,90** ok |
| `text.link-visited` / `surface.card` | texte | #5B4A8E / #FFFFFF : **7,46** ok | #C7B8F5 / #16232A : **8,87** ok | #CBBDF6 / #102A27 : **8,79** ok |
| `text.link-visited` / `surface.raised` | texte | #5B4A8E / #FFFFFF : **7,46** ok | #C7B8F5 / #1E2D35 : **7,83** ok | #CBBDF6 / #173632 : **7,55** ok |
| `text.link-visited` / `surface.band` | texte | #5B4A8E / #E6F6F1 : **6,68** ok | #C7B8F5 / #143039 : **7,68** ok | #CBBDF6 / #0E3834 : **7,44** ok |
| `text.on-inverse` / `surface.inverse` | texte | #FFFFFF / #00657F : **6,63** ok | #E9F0F2 / #0B1418 : **16,15** ok | #E6F5F1 / #071715 : **16,37** ok |
| `text.on-action` / `action.bg` | texte | #004A63 / #00DE9F : **5,53** ok | #004A63 / #00DE9F : **5,53** ok | #004A63 / #00DE9F : **5,53** ok |
| `text.on-action` / `action.bg-hover` | texte | #004A63 / #00CC92 : **4,65** ok | #004A63 / #3DE6B5 : **6,10** ok | #004A63 / #3DE6B5 : **6,10** ok |
| `text.on-gradient` / `gradient.start` | texte | #002B38 / #00DE9F : **8,52** ok | #FFFFFF / #00624C : **7,36** ok | #FFFFFF / #00624C : **7,36** ok |
| `text.on-gradient` / `gradient.end` | texte | #002B38 / #00A1C2 : **4,90** ok | #FFFFFF / #005670 : **8,19** ok | #FFFFFF / #005670 : **8,19** ok |
| `action.bg` / `surface.page` | info | #00DE9F / #F4F4F4 : **1,60** (info) | #00DE9F / #0F1A1F : **10,06** (info) | #00DE9F / #0A1F1D : **9,74** (info) |
| `action.bg` / `surface.card` | info | #00DE9F / #FFFFFF : **1,76** (info) | #00DE9F / #16232A : **9,14** (info) | #00DE9F / #102A27 : **8,64** (info) |
| `action.bg` / `surface.header` | info | #00DE9F / #FFFFFF : **1,76** (info) | #00DE9F / #16232A : **9,14** (info) | #00DE9F / #102A27 : **8,64** (info) |
| `action.secondary` / `surface.page` | texte | #00785F / #F4F4F4 : **4,96** ok | #00DE9F / #0F1A1F : **10,06** ok | #00DE9F / #0A1F1D : **9,74** ok |
| `action.secondary` / `surface.card` | texte | #00785F / #FFFFFF : **5,45** ok | #00DE9F / #16232A : **9,14** ok | #00DE9F / #102A27 : **8,64** ok |
| `action.secondary` / `surface.band` | texte | #00785F / #E6F6F1 : **4,89** ok | #00DE9F / #143039 : **7,90** ok | #00DE9F / #0E3834 : **7,31** ok |
| `border.control` / `surface.page` | composant | #7D8F96 / #F4F4F4 : **3,06** ok | #6E848D / #0F1A1F : **4,50** ok | #628C84 / #0A1F1D : **4,57** ok |
| `border.control` / `surface.card` | composant | #7D8F96 / #FFFFFF : **3,36** ok | #6E848D / #16232A : **4,09** ok | #628C84 / #102A27 : **4,05** ok |
| `border.control` / `surface.raised` | composant | #7D8F96 / #FFFFFF : **3,36** ok | #6E848D / #1E2D35 : **3,61** ok | #628C84 / #173632 : **3,48** ok |
| `border.subtle` / `surface.page` | info | #DDE3E5 / #F4F4F4 : **1,18** (info) | #2A3B43 / #0F1A1F : **1,52** (info) | #22433E / #0A1F1D : **1,58** (info) |
| `border.subtle` / `surface.card` | info | #DDE3E5 / #FFFFFF : **1,30** (info) | #2A3B43 / #16232A : **1,38** (info) | #22433E / #102A27 : **1,40** (info) |
| `focus.ring` / `surface.page` | composant | #006A86 / #F4F4F4 : **5,61** ok | #67D2EC / #0F1A1F : **10,11** ok | #72D7EE / #0A1F1D : **10,33** ok |
| `focus.ring` / `surface.card` | composant | #006A86 / #FFFFFF : **6,17** ok | #67D2EC / #16232A : **9,18** ok | #72D7EE / #102A27 : **9,16** ok |
| `focus.ring` / `surface.raised` | composant | #006A86 / #FFFFFF : **6,17** ok | #67D2EC / #1E2D35 : **8,10** ok | #72D7EE / #173632 : **7,87** ok |
| `focus.ring` / `surface.band` | composant | #006A86 / #E6F6F1 : **5,52** ok | #67D2EC / #143039 : **7,94** ok | #72D7EE / #0E3834 : **7,75** ok |
| `focus.ring` / `surface.header` | composant | #006A86 / #FFFFFF : **6,17** ok | #67D2EC / #16232A : **9,18** ok | #72D7EE / #102A27 : **9,16** ok |
| `focus.ring` / `action.bg` | info | #006A86 / #00DE9F : **3,51** (info) | #67D2EC / #00DE9F : **1,00** (info) | #72D7EE / #00DE9F : **1,06** (info) |
| `state.success.text` / `state.success.bg` | texte | #0B6A3F / #E3F5EA : **5,88** ok | #71E2A8 / #113829 : **8,11** ok | #71E2A8 / #113829 : **8,11** ok |
| `state.success.text` / `surface.card` | texte | #0B6A3F / #FFFFFF : **6,67** ok | #71E2A8 / #16232A : **10,05** ok | #71E2A8 / #102A27 : **9,51** ok |
| `state.warning.text` / `state.warning.bg` | texte | #8A4A00 / #FFF1DB : **6,16** ok | #F6C46C / #3B2A0E : **8,55** ok | #F6C46C / #3B2A0E : **8,55** ok |
| `state.warning.text` / `surface.card` | texte | #8A4A00 / #FFFFFF : **6,86** ok | #F6C46C / #16232A : **9,96** ok | #F6C46C / #102A27 : **9,43** ok |
| `state.error.text` / `state.error.bg` | texte | #A3271C / #FDE8E5 : **6,23** ok | #FFA195 / #46201C : **7,27** ok | #FFA195 / #46201C : **7,27** ok |
| `state.error.text` / `surface.card` | texte | #A3271C / #FFFFFF : **7,33** ok | #FFA195 / #16232A : **8,24** ok | #FFA195 / #102A27 : **7,80** ok |
| `state.info.text` / `state.info.bg` | texte | #005B8A / #E3F0F8 : **6,32** ok | #82CBF4 / #0F3045 : **7,72** ok | #82CBF4 / #0F3045 : **7,72** ok |
| `state.info.text` / `surface.card` | texte | #005B8A / #FFFFFF : **7,33** ok | #82CBF4 / #16232A : **9,02** ok | #82CBF4 / #102A27 : **8,53** ok |
| `score.high.text` / `score.high.bg` | texte | #085D3A / #DCFAE6 : **7,15** ok | #75E0A7 / #053321 : **8,64** ok | #75E0A7 / #053321 : **8,64** ok |
| `score.mid.text` / `score.mid.bg` | texte | #93370D / #FFEAD5 : **6,44** ok | #FDB022 / #4E1D09 : **7,59** ok | #FDB022 / #4E1D09 : **7,59** ok |
| `score.low.text` / `score.low.bg` | texte | #912018 / #FEE4E2 : **7,18** ok | #FDA29B / #55160C : **7,18** ok | #FDA29B / #55160C : **7,18** ok |
| `score.high.bg` / `surface.card` | info | #DCFAE6 / #FFFFFF : **1,11** (info) | #053321 / #16232A : **1,15** (info) | #053321 / #102A27 : **1,09** (info) |
| `score.high.bg` / `surface.page` | info | #DCFAE6 / #F4F4F4 : **1,01** (info) | #053321 / #0F1A1F : **1,26** (info) | #053321 / #0A1F1D : **1,22** (info) |
| `score.dot.excellent` / `surface.page` | composant | #067A50 / #F4F4F4 : **4,89** ok | #3CCB8C / #0F1A1F : **8,51** ok | #3CCB8C / #0A1F1D : **8,24** ok |
| `score.dot.excellent` / `surface.card` | composant | #067A50 / #FFFFFF : **5,37** ok | #3CCB8C / #16232A : **7,73** ok | #3CCB8C / #102A27 : **7,32** ok |
| `score.dot.excellent` / `surface.raised` | composant | #067A50 / #FFFFFF : **5,37** ok | #3CCB8C / #1E2D35 : **6,82** ok | #3CCB8C / #173632 : **6,28** ok |
| `score.dot.good` / `surface.page` | composant | #4D7C0F / #F4F4F4 : **4,54** ok | #A3D95B / #0F1A1F : **10,64** ok | #A3D95B / #0A1F1D : **10,30** ok |
| `score.dot.good` / `surface.card` | composant | #4D7C0F / #FFFFFF : **4,99** ok | #A3D95B / #16232A : **9,66** ok | #A3D95B / #102A27 : **9,14** ok |
| `score.dot.good` / `surface.raised` | composant | #4D7C0F / #FFFFFF : **4,99** ok | #A3D95B / #1E2D35 : **8,52** ok | #A3D95B / #173632 : **7,85** ok |
| `score.dot.fair` / `surface.page` | composant | #B45309 / #F4F4F4 : **4,57** ok | #F5B544 / #0F1A1F : **9,74** ok | #F5B544 / #0A1F1D : **9,44** ok |
| `score.dot.fair` / `surface.card` | composant | #B45309 / #FFFFFF : **5,02** ok | #F5B544 / #16232A : **8,85** ok | #F5B544 / #102A27 : **8,37** ok |
| `score.dot.fair` / `surface.raised` | composant | #B45309 / #FFFFFF : **5,02** ok | #F5B544 / #1E2D35 : **7,81** ok | #F5B544 / #173632 : **7,19** ok |
| `score.dot.poor` / `surface.page` | composant | #B93815 / #F4F4F4 : **5,25** ok | #F7895E / #0F1A1F : **7,32** ok | #F7895E / #0A1F1D : **7,09** ok |
| `score.dot.poor` / `surface.card` | composant | #B93815 / #FFFFFF : **5,77** ok | #F7895E / #16232A : **6,65** ok | #F7895E / #102A27 : **6,29** ok |
| `score.dot.poor` / `surface.raised` | composant | #B93815 / #FFFFFF : **5,77** ok | #F7895E / #1E2D35 : **5,87** ok | #F7895E / #173632 : **5,40** ok |
| `score.dot.unrated` / `surface.page` | composant | #667085 / #F4F4F4 : **4,52** ok | #98A2B3 / #0F1A1F : **6,86** ok | #98A2B3 / #0A1F1D : **6,65** ok |
| `score.dot.unrated` / `surface.card` | composant | #667085 / #FFFFFF : **4,97** ok | #98A2B3 / #16232A : **6,23** ok | #98A2B3 / #102A27 : **5,90** ok |
| `score.dot.unrated` / `surface.raised` | composant | #667085 / #FFFFFF : **4,97** ok | #98A2B3 / #1E2D35 : **5,50** ok | #98A2B3 / #173632 : **5,06** ok |

## Couples interdits (regle : #00DE9F et #00A1C2 jamais en texte sur fond clair)

| Texte | Fond (clair) | Contraste |
|---|---|---|
| #00DE9F | `surface.card` #FFFFFF | 1,76 |
| #00DE9F | `surface.page` #F4F4F4 | 1,60 |
| #00A1C2 | `surface.card` #FFFFFF | 3,05 |
| #00A1C2 | `surface.page` #F4F4F4 | 2,78 |

Couples mesures : 246 ; sous le seuil : 0.
