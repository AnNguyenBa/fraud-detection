import { ScoringTransaction } from './api.models';
import { downloadCsvFile } from './csv-export';

export const MAX_BATCH_TRANSACTIONS = 1000;

const FEATURE_KEYS = Array.from({ length: 28 }, (_, i) => `v${i + 1}`);
const REQUIRED_KEYS = ['time', 'amount', ...FEATURE_KEYS];

export interface ParsedTransactionFile {
  transactions: ScoringTransaction[];
  warnings: string[];
}

export function parseTransactionFile(
  fileName: string,
  content: string
): ParsedTransactionFile {
  const trimmed = content.replace(/^\uFEFF/, '').trim();
  if (!trimmed) {
    throw new Error('Tệp tải lên đang trống.');
  }

  const lowerName = fileName.toLowerCase();
  if (lowerName.endsWith('.json') || trimmed.startsWith('{') || trimmed.startsWith('[')) {
    return parseJsonTransactions(trimmed);
  }
  return parseCsvTransactions(trimmed);
}

function parseJsonTransactions(content: string): ParsedTransactionFile {
  let raw: unknown;
  try {
    raw = JSON.parse(content);
  } catch {
    throw new Error('Tệp JSON không đúng cú pháp.');
  }

  let items: unknown;
  if (Array.isArray(raw)) {
    items = raw;
  } else if (typeof raw === 'object' && raw !== null && 'transactions' in raw) {
    items = (raw as { transactions: unknown }).transactions;
  } else {
    throw new Error('Tệp JSON phải là mảng giao dịch [...] hoặc đối tượng { "transactions": [...] }.');
  }

  if (!Array.isArray(items) || items.length === 0) {
    throw new Error('Danh sách giao dịch trong tệp JSON đang trống.');
  }
  if (items.length > MAX_BATCH_TRANSACTIONS) {
    throw new Error(`Mỗi lô chỉ hỗ trợ tối đa ${MAX_BATCH_TRANSACTIONS} giao dịch (tệp có ${items.length} dòng).`);
  }

  const transactions = items.map((item, idx) => {
    if (typeof item !== 'object' || item === null) {
      throw new Error(`Mục #${idx + 1} trong JSON không phải đối tượng hợp lệ.`);
    }
    const normalized: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(item)) {
      normalized[k.trim().toLowerCase()] = v;
    }
    return validateRowRecord(normalized, `Mục #${idx + 1}`);
  });

  return { transactions, warnings: [] };
}

function parseCsvTransactions(content: string): ParsedTransactionFile {
  const lines = content
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.length > 0);

  if (lines.length < 2) {
    throw new Error('Tệp CSV cần có dòng tiêu đề và ít nhất 1 dòng dữ liệu giao dịch.');
  }

  const delimiter = detectDelimiter(lines[0]);
  const headers = splitCsvLine(lines[0], delimiter).map((h) => h.trim().toLowerCase());

  const missingHeaders = REQUIRED_KEYS.filter((key) => !headers.includes(key));
  if (missingHeaders.length > 0) {
    throw new Error(
      `Tệp CSV thiếu các cột bắt buộc: ${missingHeaders.slice(0, 6).join(', ')}${missingHeaders.length > 6 ? '…' : ''}.`
    );
  }

  const dataLines = lines.slice(1);
  if (dataLines.length > MAX_BATCH_TRANSACTIONS) {
    throw new Error(
      `Mỗi lô chỉ hỗ trợ tối đa ${MAX_BATCH_TRANSACTIONS} giao dịch (tệp có ${dataLines.length} dòng dữ liệu).`
    );
  }

  const transactions: ScoringTransaction[] = [];
  for (let i = 0; i < dataLines.length; i++) {
    const cells = splitCsvLine(dataLines[i], delimiter);
    if (cells.length !== headers.length) {
      throw new Error(
        `Dòng ${i + 2}: số cột (${cells.length}) không khớp với dòng tiêu đề (${headers.length}).`
      );
    }
    const record: Record<string, unknown> = {};
    headers.forEach((header, colIdx) => {
      record[header] = cells[colIdx];
    });
    transactions.push(validateRowRecord(record, `Dòng ${i + 2}`));
  }

  return { transactions, warnings: [] };
}

function validateRowRecord(
  record: Record<string, unknown>,
  rowLabel: string
): ScoringTransaction {
  const time = toFiniteNumber(record['time'], rowLabel, 'time');
  const amount = toFiniteNumber(record['amount'], rowLabel, 'amount');

  if (time < 0) {
    throw new Error(`${rowLabel}: giá trị "time" phải lớn hơn hoặc bằng 0.`);
  }
  if (amount < 0) {
    throw new Error(`${rowLabel}: giá trị "amount" phải lớn hơn hoặc bằng 0.`);
  }

  const txn: ScoringTransaction = { time, amount };
  for (const key of FEATURE_KEYS) {
    txn[key] = toFiniteNumber(record[key], rowLabel, key);
  }
  return txn;
}

function toFiniteNumber(raw: unknown, rowLabel: string, field: string): number {
  if (typeof raw === 'number') {
    if (Number.isFinite(raw)) {
      return raw;
    }
    throw new Error(`${rowLabel}: cột "${field}" không phải số hợp lệ.`);
  }
  if (typeof raw === 'string') {
    const cleaned = raw.trim();
    if (cleaned.length > 0) {
      const parsed = Number(cleaned);
      if (Number.isFinite(parsed)) {
        return parsed;
      }
    }
  }
  throw new Error(`${rowLabel}: thiếu hoặc sai định dạng số ở cột "${field}".`);
}

function detectDelimiter(headerLine: string): ',' | ';' {
  const commaCount = (headerLine.match(/,/g) ?? []).length;
  const semiCount = (headerLine.match(/;/g) ?? []).length;
  return semiCount > commaCount ? ';' : ',';
}

function splitCsvLine(line: string, delimiter: ',' | ';'): string[] {
  const result: string[] = [];
  let current = '';
  let inQuotes = false;

  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (ch === '"') {
      if (inQuotes && line[i + 1] === '"') {
        current += '"';
        i += 1;
      } else {
        inQuotes = !inQuotes;
      }
    } else if (ch === delimiter && !inQuotes) {
      result.push(current.trim());
      current = '';
    } else {
      current += ch;
    }
  }
  result.push(current.trim());
  return result;
}

export function downloadSampleScoringCsv(): void {
  const headers = ['Time', ...FEATURE_KEYS.map((k) => k.toUpperCase()), 'Amount'];
  const normalRow = [
    150120,
    -0.42, 0.31, 0.55, -0.18, 0.22, -0.11, 0.08, -0.05, 0.19, 0.14, -0.25, 0.32, 0.04, 0.11,
    -0.09, 0.16, 0.07, -0.12, 0.05, 0.02, -0.04, 0.13, -0.06, 0.08, 0.11, -0.03, 0.01, 0.02,
    45.5
  ];
  const suspiciousRow = [
    150480,
    -1.15, 0.85, -1.3, 1.95, -0.6, 0.45, -1.1, 0.3, -0.9, -2.4, 1.6, -2.5, 0.1, -2.6,
    0.2, -1.4, -1.8, -0.5, 0.4, 0.25, 0.35, -0.15, 0.1, -0.2, 0.15, 0.08, 0.12, -0.05,
    1250.0
  ];
  const highRiskRow = [
    150900,
    -3.4, 2.9, -4.6, 4.1, -1.9, -1.2, -4.1, 1.1, -2.8, -5.4, 3.6, -6.2, 0.2, -7.1,
    0.1, -4.5, -6.8, -2.1, 1.3, 0.65, 0.82, -0.35, 0.18, -0.45, 0.22, 0.14, 0.48, 0.21,
    2180.0
  ];

  downloadCsvFile('mau-giao-dich-cham-diem.csv', headers, [
    normalRow,
    suspiciousRow,
    highRiskRow
  ]);
}
