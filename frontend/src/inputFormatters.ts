export function formatCpf(value: string) {
  const digits = value.replace(/\D/g, '').slice(0, 11)
  if (digits.length <= 3) return digits
  if (digits.length <= 6) return `${digits.slice(0, 3)}.${digits.slice(3)}`
  if (digits.length <= 9) return `${digits.slice(0, 3)}.${digits.slice(3, 6)}.${digits.slice(6)}`
  return `${digits.slice(0, 3)}.${digits.slice(3, 6)}.${digits.slice(6, 9)}-${digits.slice(9)}`
}

export function formatBrazilianPhone(value: string) {
  const trimmed = value.trim()
  const hasCountryPrefix = trimmed.startsWith('+')
  let digits = value.replace(/\D/g, '').slice(0, 15)

  if (hasCountryPrefix && digits.length <= 2) return `+${digits}`
  if (hasCountryPrefix && digits.startsWith('55')) {
    digits = digits.slice(2)
    if (digits.length <= 2) return `+55${digits ? ` (${digits}` : ''}`
    return `+55 ${formatDomesticPhone(digits.slice(0, 11))}`
  }
  if (!hasCountryPrefix && digits.length > 11 && digits.startsWith('55')) {
    return `+55 ${formatDomesticPhone(digits.slice(2, 13))}`
  }
  if (hasCountryPrefix) return `+${digits}`
  return formatDomesticPhone(digits.slice(0, 11))
}

export function formatCep(value: string) {
  const digits = value.replace(/\D/g, '').slice(0, 8)
  return digits.length > 5 ? `${digits.slice(0, 5)}-${digits.slice(5)}` : digits
}

export function formatState(value: string) {
  return value.replace(/[^a-z]/gi, '').slice(0, 2).toUpperCase()
}

export function formatCid10(value: string) {
  const code = value.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 7)
  return code.length > 3 ? `${code.slice(0, 3)}.${code.slice(3)}` : code
}

export function formatMoneyInput(value: string) {
  const normalized = value.replace(/[^\d,.]/g, '')
  const separatorIndex = normalized.search(/[,.]/)
  const integer = (separatorIndex === -1 ? normalized : normalized.slice(0, separatorIndex)).slice(0, 8)
  if (separatorIndex === -1) return integer

  const fraction = normalized.slice(separatorIndex + 1).replace(/\D/g, '').slice(0, 2)
  return `${integer || '0'},${fraction}`
}

export function formatPatientSearch(value: string) {
  if (!/^[\d.\-\s]*$/.test(value)) return value.slice(0, 150)
  return formatCpf(value)
}

function formatDomesticPhone(digits: string) {
  if (digits.length <= 2) return digits ? `(${digits}` : ''
  const areaCode = digits.slice(0, 2)
  const subscriber = digits.slice(2)
  if (subscriber.length <= 4) return `(${areaCode}) ${subscriber}`
  const split = subscriber.length > 8 ? 5 : 4
  return `(${areaCode}) ${subscriber.slice(0, split)}-${subscriber.slice(split, 9)}`
}
