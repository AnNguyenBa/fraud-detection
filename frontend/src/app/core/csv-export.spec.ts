import { buildCsvContent, escapeCsvCell } from './csv-export';

describe('csv-export', () => {
  it('escapes quotes, commas, and spreadsheet formulas safely', () => {
    expect(escapeCsvCell('hello, world')).toBe('"hello, world"');
    expect(escapeCsvCell('say "hi"')).toBe('"say ""hi"""');
    expect(escapeCsvCell('=SUM(A1:A2)')).toBe("'=SUM(A1:A2)");
    expect(escapeCsvCell(-12.34)).toBe('-12.34');
  });

  it('builds UTF-8 BOM CSV content with CRLF line endings', () => {
    const csv = buildCsvContent(['Mã', 'Số tiền'], [[1, 250.5]]);
    expect(csv.startsWith('\uFEFF')).toBeTrue();
    expect(csv).toBe('\uFEFFMã,Số tiền\r\n1,250.5');
  });
});
