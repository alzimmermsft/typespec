import { describe, expect, it, vi } from "vitest";
import { addSchema, createSchemas } from "../src/common/schemas.js";
import {
  createArraySchema,
  createObjectSchema,
  createProperty,
  createStringSchema,
} from "../src/common/schemas/model.js";

describe("indexed schema registration", () => {
  it("serializes stable shapes once per registration and preserves identity", () => {
    const schemas = createSchemas(true);
    const element = addSchema(schemas, createStringSchema("string", ""));
    const stringify = vi.spyOn(JSON, "stringify");
    try {
      for (let i = 0; i < 1_000; i++) {
        addSchema(schemas, createArraySchema(`Array${i}`, "", element));
      }
      expect(schemas.arrays).toHaveLength(1_000);
      expect(stringify.mock.calls.length).toBe(1_000);
    } finally {
      stringify.mockRestore();
    }
    expect(addSchema(schemas, createArraySchema("Array0", "", element))).toBe(schemas.arrays?.[0]);
  });

  it("rechecks mutable entries and preserves the first cyclic entry cutoff", () => {
    const schemas = createSchemas(true);
    const obj = addSchema(schemas, createObjectSchema("Node", ""));
    const mutable = addSchema(schemas, createArraySchema("Nodes", "", obj));
    const element = addSchema(schemas, createStringSchema("string", ""));
    const stable = addSchema(schemas, createArraySchema("Strings", "", element));
    expect(addSchema(schemas, createArraySchema("Nodes", "", obj))).toBe(mutable);
    expect(addSchema(schemas, createArraySchema("Strings", "", element))).toBe(stable);

    obj.properties = [createProperty("children", "", mutable)];
    expect(addSchema(schemas, createArraySchema("Strings", "", element))).not.toBe(stable);
    expect(() => addSchema(schemas, mutable)).toThrow("Duplicate !");
  });
});
