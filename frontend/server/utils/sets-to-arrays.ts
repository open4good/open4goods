const isPlainObject = (value: object): value is Record<string, unknown> => {
  const prototype = Object.getPrototypeOf(value)
  return prototype === Object.prototype || prototype === null
}

/**
 * Turns every `Set` of a JSON body into an array, at any depth (GOU-3824).
 *
 * The generated OpenAPI client decodes `uniqueItems` arrays into `Set`s
 * (`ProductExternalIdsDto.mpn`, `ProductBaseDto.excludedCauses`,
 * `ProductAttributeSourceDto.sources`...), which `JSON.stringify` writes as
 * `{}`. Only plain objects and arrays are walked; dates and other instances
 * keep their own `toJSON`. Branches without a `Set` keep their reference, so
 * a body without any `Set` is returned as is.
 */
export const setsToArrays = <T>(value: T): T => convert(value) as T

const convert = (value: unknown): unknown => {
  if (value === null || typeof value !== 'object') {
    return value
  }

  if (value instanceof Set) {
    return Array.from(value, convert)
  }

  if (Array.isArray(value)) {
    let copy: unknown[] | undefined
    value.forEach((item, index) => {
      const converted = convert(item)
      if (converted !== item) {
        copy ??= value.slice()
        copy[index] = converted
      }
    })
    return copy ?? value
  }

  if (!isPlainObject(value)) {
    return value
  }

  let copy: Record<string, unknown> | undefined
  for (const [key, item] of Object.entries(value)) {
    const converted = convert(item)
    if (converted !== item) {
      copy ??= { ...value }
      copy[key] = converted
    }
  }
  return copy ?? value
}
