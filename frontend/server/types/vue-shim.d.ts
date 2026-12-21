// Server specs mount app components (e.g. server/api/products/[gtin].dom.spec.ts);
// the server TypeScript project has no Vue plugin, so declare `.vue` modules.
declare module '*.vue' {
  import type { DefineComponent } from 'vue'

  const component: DefineComponent
  export default component
}
