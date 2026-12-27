package dev.imagh.pft.ledger.validation

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.tag.Tag
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

private fun tag(
    id: String,
    name: String,
) = Tag(EntityMeta(TagId(id), Instant.EPOCH, Instant.EPOCH, UserId("u"), DeviceId("d")), name)

private val live = listOf(tag("t1", "Travel"), tag("t2", "Food"))

private fun requireFree(
    name: String,
    except: TagId? = null,
) = Validation.requireNameFree(live, name, except, "goal") { it.name }

/** The "no other live record has this name" rule that budgets and goals share. */
class ValidationRequireNameFreeTest :
    FunSpec({
        test("a name nothing has is free") {
            requireFree("Books")
            Validation.requireNameFree(emptyList<Tag>(), "Travel", null, "goal") { it.name }
        }

        test("a name another record has, whatever the case or padding, is DuplicateName of that kind") {
            listOf("Travel", "travel", "  TRAVEL ").forEach {
                shouldThrow<LedgerError.DuplicateName> { requireFree(it) }.what shouldBe "goal"
            }
        }

        test("the record being edited may keep or re-case its own name") {
            requireFree("travel", except = TagId("t1"))
        }

        test("the record being edited may not take another record's name") {
            shouldThrow<LedgerError.DuplicateName> { requireFree("food", except = TagId("t1")) }
        }

        test("the refusal does not carry the name") {
            val error = shouldThrow<LedgerError.DuplicateName> { requireFree("travel") }

            error.message shouldBe "A goal with this name already exists"
        }
    })
