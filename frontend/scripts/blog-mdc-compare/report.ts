import { worstSeverity, type Difference } from './compare.ts'

export interface ViewportResult {
  viewport: string
  differences: Difference[]
  /** Screenshot files, relative to the output directory (diff image only when pixels differ). */
  screenshots: string[]
}

export interface ArticleResult {
  slug: string
  viewports: ViewportResult[]
  error?: string
}

const cell = (s: string) =>
  s.replace(/\\/g, '\\\\').replace(/\|/g, '\\|').replace(/\n/g, ' ')

export const articleVerdict = (a: ArticleResult): string =>
  a.error
    ? 'erreur'
    : (worstSeverity(a.viewports.flatMap(v => v.differences)) ?? 'identique')

/** Markdown report; articles keep the given order (priority article first). */
export const renderReport = (
  articles: ArticleResult[],
  meta: { off: string; on: string; date: string }
): string => {
  const count = (v: string) =>
    articles.filter(a => articleVerdict(a) === v).length
  const lines = [
    '# Blog : comparaison drapeau MDC off / on',
    '',
    `- off : ${meta.off}`,
    `- on : ${meta.on}`,
    `- date : ${meta.date}`,
    `- articles : ${articles.length} (identique ${count('identique')}, cosmétique ${count('cosmétique')}, attendu ${count('attendu')}, bloquant ${count('bloquant')}, erreur ${count('erreur')})`,
    '',
    "Verdict = écart le plus grave de l'article. Bloquant : texte, titres ou ancres, liens, images, widgets ou statut différents, ou widget vidé par la chaîne MDC. Attendu : même état des deux côtés, dû à l'environnement. Cosmétique : pixels seulement.",
    '',
  ]
  for (const a of articles) {
    lines.push(`## ${a.slug} : ${articleVerdict(a)}`, '')
    if (a.error) lines.push(`- ERREUR : ${cell(a.error)}`, '')
    for (const v of a.viewports) {
      lines.push(`### ${v.viewport}`, '')
      if (v.differences.length) {
        lines.push(
          '| écart | classement | détail | explication |',
          '| --- | --- | --- | --- |',
          ...v.differences.map(
            d =>
              `| ${d.kind} | ${d.severity} | ${cell(d.detail)} | ${cell(d.reason)} |`
          ),
          ''
        )
      } else lines.push('Aucun écart.', '')
      if (v.screenshots.length)
        lines.push(`Captures : ${v.screenshots.join(', ')}`, '')
    }
  }
  return lines.join('\n')
}
