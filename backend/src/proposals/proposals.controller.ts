import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Post,
  UseGuards,
} from '@nestjs/common';
import { ApiBearerAuth, ApiTags } from '@nestjs/swagger';
import { CurrentUser } from '../auth/current-user.decorator';
import { AuthenticatedUser } from '../auth/jwt.strategy';
import { JwtAuthGuard } from '../auth/jwt-auth.guard';
import { AcceptProposalDto, ProposeSpeciesDto } from './dto/proposal.dto';
import { ProposalsService } from './proposals.service';

@ApiTags('proposals')
@ApiBearerAuth('access-token')
@Controller('flowers/:id/proposals')
@UseGuards(JwtAuthGuard)
export class ProposalsController {
  constructor(private readonly proposals: ProposalsService) {}

  /** Un ami propose une espèce. */
  @Post()
  propose(
    @CurrentUser() user: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) flowerId: string,
    @Body() dto: ProposeSpeciesDto,
  ) {
    return this.proposals.propose(user.userId, flowerId, dto);
  }

  /** Le propriétaire liste les propositions reçues. */
  @Get()
  list(
    @CurrentUser() user: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) flowerId: string,
  ) {
    return this.proposals.listForFlower(user.userId, flowerId);
  }

  /** Le propriétaire accepte une proposition. */
  @Post(':proposalId/accept')
  @HttpCode(HttpStatus.OK)
  accept(
    @CurrentUser() user: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) flowerId: string,
    @Param('proposalId', ParseUUIDPipe) proposalId: string,
    @Body() dto?: AcceptProposalDto,
  ) {
    return this.proposals.accept(
      user.userId,
      flowerId,
      proposalId,
      dto?.encryptedPayload,
    );
  }

  /** Le propriétaire remercie l'auteur d'une proposition (« Merci 🌸 » en un tap). */
  @Post(':proposalId/thanks')
  @HttpCode(HttpStatus.OK)
  thank(
    @CurrentUser() user: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) flowerId: string,
    @Param('proposalId', ParseUUIDPipe) proposalId: string,
  ) {
    return this.proposals.thank(user.userId, flowerId, proposalId);
  }

  /** Le propriétaire refuse une proposition (elle est retirée). */
  @Delete(':proposalId')
  @HttpCode(HttpStatus.NO_CONTENT)
  reject(
    @CurrentUser() user: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) flowerId: string,
    @Param('proposalId', ParseUUIDPipe) proposalId: string,
  ) {
    return this.proposals.reject(user.userId, flowerId, proposalId);
  }
}
