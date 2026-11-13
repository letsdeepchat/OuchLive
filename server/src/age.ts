/** Parses DD/MM/YYYY and checks it is a real calendar date. Mirrors the app's AgeGate. */
export function parseBirthDate(input: string): { year: number; month: number; day: number } | null {
  const m = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(input.trim());
  if (!m) return null;
  const day = Number(m[1]);
  const month = Number(m[2]);
  const year = Number(m[3]);
  if (year < 1900 || month < 1 || month > 12) return null;
  const dim = new Date(Date.UTC(year, month, 0)).getUTCDate();
  if (day < 1 || day > dim) return null;
  return { year, month, day };
}

export function ageOn(dob: { year: number; month: number; day: number }, today: Date): number {
  const y = today.getUTCFullYear();
  const mo = today.getUTCMonth() + 1;
  const d = today.getUTCDate();
  const had = mo > dob.month || (mo === dob.month && d >= dob.day);
  return y - dob.year - (had ? 0 : 1);
}
