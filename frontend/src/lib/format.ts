export function formatCurrency(value: number): string {
  return new Intl.NumberFormat('pt-BR', {
    style: 'currency',
    currency: 'BRL',
  }).format(value);
}

export function formatDate(isoDate: string): string {
  if (!isoDate) return '-';
  const parts = isoDate.split('-');
  if (parts.length === 3) {
    return `${parts[2]}/${parts[1]}/${parts[0]}`;
  }
  return isoDate;
}

export function formatDateTime(isoInstant: string | null | undefined): string {
  if (!isoInstant) return '-';
  const date = new Date(isoInstant);
  return new Intl.DateTimeFormat('pt-BR', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(date);
}

export function generateUuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'idemp-' + Math.random().toString(36).slice(2) + '-' + Date.now();
}

export function generateValidCpf(): string {
  const digits: number[] = [];
  do {
    digits.length = 0;
    for (let i = 0; i < 9; i++) {
      digits.push(Math.floor(Math.random() * 10));
    }
  } while (digits.every((d) => d === digits[0]));

  const calcDigit = (base: number[]) => {
    const sum = base.reduce((acc, digit, idx) => acc + digit * (base.length + 1 - idx), 0);
    const rem = sum % 11;
    return rem < 2 ? 0 : 11 - rem;
  };

  digits.push(calcDigit(digits));
  digits.push(calcDigit(digits));

  const raw = digits.join('');
  return `${raw.slice(0, 3)}.${raw.slice(3, 6)}.${raw.slice(6, 9)}-${raw.slice(9, 11)}`;
}
