import { parseTransactionFile } from './transaction-file-parser';

describe('transaction-file-parser', () => {
  const vCols = Array.from({ length: 28 }, (_, i) => `V${i + 1}`);
  const vVals = Array.from({ length: 28 }, (_, i) => ((i + 1) * 0.1).toFixed(2));

  it('parses valid CSV with Time, V1..V28, Amount and optional Class column', () => {
    const header = ['Time', ...vCols, 'Amount', 'Class'].join(',');
    const row = ['150000', ...vVals, '250.75', '0'].join(',');
    const parsed = parseTransactionFile('batch.csv', `${header}\n${row}`);

    expect(parsed.transactions.length).toBe(1);
    expect(parsed.transactions[0].time).toBe(150000);
    expect(parsed.transactions[0].amount).toBe(250.75);
    expect(parsed.transactions[0]['v1']).toBe(0.1);
    expect(parsed.transactions[0]['v28']).toBe(2.8);
  });

  it('parses valid JSON array with case-insensitive keys', () => {
    const obj: Record<string, number> = { Time: 120, Amount: 50 };
    for (let i = 1; i <= 28; i++) {
      obj[`V${i}`] = 0.05;
    }
    const parsed = parseTransactionFile('batch.json', JSON.stringify([obj]));

    expect(parsed.transactions.length).toBe(1);
    expect(parsed.transactions[0].time).toBe(120);
    expect(parsed.transactions[0]['v14']).toBe(0.05);
  });

  it('throws a clear Vietnamese error when required columns are missing', () => {
    expect(() => parseTransactionFile('bad.csv', 'Time,Amount\n100,20')).toThrowError(
      /thiếu các cột bắt buộc/
    );
  });
});
