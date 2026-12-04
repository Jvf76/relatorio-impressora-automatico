const { test } = require("node:test");
const assert = require("node:assert/strict");
require("../collector/PrinterCollector/extract.js");
const parse = global.PrinterExtract.parse;
const fixture =
  "Contagem pág.\n999999\nLados monocromáticos impressos\nA4-Papel Comum\n1200\nEnvelope C5-Envelope\n16\nTotal\n1216\nInformação N-up\nTotal\n9\nNúmero de série\nTEST12345\nNome do modelo\nLexmark MX511de";
test("selects exact approved counter, not nearby total", () =>
  assert.equal(parse(fixture).counter, 1216));
test("table tabs supported", () =>
  assert.equal(parse(fixture.replace(/\n/g, "\t")).counter, 1216));
test("missing section never returns zero", () =>
  assert.throws(() =>
    parse(
      fixture.replace("Lados monocromáticos impressos", "Lados selecionados"),
    ),
  ));
test("duplicate section rejected", () =>
  assert.throws(() =>
    parse(fixture + "\nLados monocromáticos impressos\nTotal\n4"),
  ));
test("missing identity rejected", () =>
  assert.throws(() => parse(fixture.replace("TEST12345", ""))));
test("wrong printer not silently supported", () =>
  assert.throws(() =>
    parse(fixture.replace("Lexmark MX511de", "Ricoh SP3710")),
  ));
test("malformed counter rejected", () =>
  assert.throws(() => parse(fixture.replace("1216", "12abc"))));
