// GOU-3625 : syntaxe PostCSS pour les fichiers .vue.
//
// postcss-html découpe le fichier et analyse chaque bloc <style> selon son attribut lang.
// On remplace la syntaxe par défaut de lang="sass" (postcss-sass, qui plante) par
// syntaxe-sass.mjs ; lang="scss" passe par postcss-scss.
//
// Dépendances : postcss-html, postcss-scss (devDependencies du frontend).

import { createRequire } from 'node:module'
import syntaxeSass from './syntaxe-sass.mjs'

const require = createRequire(import.meta.url)
const postcssHtml = require('postcss-html')
const postcssScss = require('postcss-scss')

export default postcssHtml({ sass: syntaxeSass, scss: postcssScss })
